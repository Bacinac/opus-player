// The machine's own player, where OPUS runs as an app on a Ponistra OS seat:
// mpv on the machine's GPU, reached through the agent's bridge on the loopback
// address (agent/API.md in ponistra-os, Player). The page stays the remote; the
// picture is mpv's, over the whole screen.

export const BRIDGE = 'ws://127.0.0.1:8180/v1/seat/player';

/** how long the bridge has to answer and say what it decodes */
const PATIENCE = 2000;

export type SeatPicture = { codec: string; depth: number; width: number; height: number };
export type SeatAbility = { video: SeatPicture[]; hdr: boolean; channels: number };
export type SeatTrack = {
	id: number;
	type: 'video' | 'audio' | 'sub';
	lang: string;
	title: string;
	codec: string;
	selected: boolean;
};
export type SeatState = {
	state: 'idle' | 'loading' | 'playing' | 'paused';
	position: number;
	duration: number;
	volume: number;
	mute: boolean;
	hwdec: string;
	tracks: SeatTrack[];
};
export type SeatSubtitle = { url: string; lang: string; title: string };
export type SeatFault = { code: string; message: string };

/** Why there is no seat to play on although this page is on one. */
export class SeatRefused extends Error {
	constructor(readonly why: 'unreachable' | 'silent') {
		super(why);
	}
}

/** Whether this page is allowed onto the machine's loopback address without
 *  asking. Only a seat's Chromium is told so, by policy, for the Player's
 *  origin; anywhere else trying the bridge would put a permission prompt in
 *  front of every film. */
export async function onSeat(): Promise<boolean> {
	try {
		const asked = await navigator.permissions.query({ name: 'loopback-network' as PermissionName });
		return asked.state === 'granted';
	} catch {
		return false;
	}
}

export class Seat {
	ability: SeatAbility;
	now: SeatState | null = null;
	/** `eof` or `quit` once the film has ended on its own or its window was closed */
	ended = '';
	fault: SeatFault | null = null;
	/** the bridge closed under a film: the agent restarted, or another window took it */
	lost = false;

	#socket: WebSocket;
	#leaving = false;
	#prefer: { audio: string; text: string } | null = null;

	private constructor(socket: WebSocket, ability: SeatAbility) {
		this.#socket = socket;
		this.ability = ability;
		socket.addEventListener('message', (event) => this.#heard(String(event.data)));
		socket.addEventListener('close', () => {
			if (!this.#leaving) this.lost = true;
		});
	}

	/** The bridge, once it has said what this machine decodes. A bridge that
	 *  connects and stays silent about it is refused rather than guessed at. */
	static connect(address = BRIDGE, patience = PATIENCE): Promise<Seat> {
		return new Promise((done, failed) => {
			let socket: WebSocket;
			try {
				socket = new WebSocket(address);
			} catch {
				failed(new SeatRefused('unreachable'));
				return;
			}
			let opened = false;
			const give = (why: 'unreachable' | 'silent') => {
				clearTimeout(timer);
				socket.removeEventListener('message', said);
				socket.close();
				failed(new SeatRefused(why));
			};
			const timer = setTimeout(() => give(opened ? 'silent' : 'unreachable'), patience);
			const said = (event: MessageEvent) => {
				const message = parse(String(event.data));
				if (message?.event !== 'ability') return;
				const able = ability(message);
				if (!able) {
					give('silent');
					return;
				}
				clearTimeout(timer);
				socket.removeEventListener('message', said);
				done(new Seat(socket, able));
			};
			socket.addEventListener('open', () => (opened = true));
			socket.addEventListener('message', said);
			socket.addEventListener('close', () => {
				clearTimeout(timer);
				failed(new SeatRefused(opened ? 'silent' : 'unreachable'));
			});
		});
	}

	/** Whether the GPU decodes this picture. A depth nobody recorded is not
	 *  assumed to be eight bits: the film goes to the server's encoder instead. */
	decodes(codec: string, width: number, height: number, depth: number | null): boolean {
		if (!depth) return false;
		const name = (codec ?? '').toLowerCase();
		return this.ability.video.some(
			(can) => can.codec.toLowerCase() === name && can.depth >= depth && can.width >= width && can.height >= height
		);
	}

	/** `audio` and `text` are the languages the profile asks for; they are picked
	 *  once mpv has said which tracks the film holds. */
	open(url: string, start: number, title: string, subtitles: SeatSubtitle[], audio: string, text: string) {
		this.ended = '';
		this.fault = null;
		this.now = null;
		this.#prefer = { audio, text };
		this.#say({ cmd: 'open', url, start, title, subtitles });
	}

	toggle() {
		this.#say({ cmd: this.now?.state === 'playing' ? 'pause' : 'resume' });
	}

	seek(position: number) {
		this.#say({ cmd: 'seek', position });
	}

	audio(track: number) {
		this.#say({ cmd: 'audio', track });
	}

	/** `0` takes the subtitles away */
	subtitle(track: number) {
		this.#say({ cmd: 'subtitle', track });
	}

	stop() {
		this.#say({ cmd: 'stop' });
	}

	/** Let go of the machine's player; the agent quits mpv when the bridge closes. */
	close() {
		this.#leaving = true;
		this.#socket.close();
	}

	#say(command: Record<string, unknown>) {
		if (this.#socket.readyState === WebSocket.OPEN) this.#socket.send(JSON.stringify(command));
	}

	#heard(raw: string) {
		const message = parse(raw);
		if (!message) return;
		if (message.event === 'state') {
			this.now = message as unknown as SeatState;
			this.#choose();
		} else if (message.event === 'ended') {
			const reason = String(message.reason ?? '');
			// a stop is ours, and one after a fault must not close the film over it
			if (reason !== 'stop' && !this.fault) this.ended = reason;
		} else if (message.event === 'error' && message.code !== 'bad_request') {
			this.fault = { code: String(message.code ?? ''), message: String(message.message ?? '') };
		}
	}

	#choose() {
		const tracks = this.now?.tracks ?? [];
		if (!this.#prefer || !tracks.length) return;
		const { audio, text } = this.#prefer;
		this.#prefer = null;
		const sound = tracks.find((track) => track.type === 'audio' && audio && track.lang === audio);
		if (sound && !sound.selected) this.audio(sound.id);
		const words = tracks.find((track) => track.type === 'sub' && text && track.lang === text);
		if (words && !words.selected) this.subtitle(words.id);
	}
}

function parse(raw: string): Record<string, unknown> | null {
	try {
		const value = JSON.parse(raw);
		return value && typeof value === 'object' ? value : null;
	} catch {
		return null;
	}
}

/** what the bridge said it decodes, or null where it said it in a shape that
 *  cannot be read: a half answer is no answer */
function ability(message: Record<string, unknown>): SeatAbility | null {
	const { video, hdr, channels } = message;
	if (!Array.isArray(video) || typeof hdr !== 'boolean' || typeof channels !== 'number' || channels < 1) return null;
	const pictures = video.filter(
		(can): can is SeatPicture =>
			typeof can?.codec === 'string' &&
			typeof can.depth === 'number' &&
			typeof can.width === 'number' &&
			typeof can.height === 'number'
	);
	if (pictures.length !== video.length) return null;
	return { video: pictures, hdr, channels };
}
