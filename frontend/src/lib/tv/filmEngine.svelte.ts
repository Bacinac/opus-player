import { t } from '#lib/i18n/index.js';
import { request, withLang } from '#lib/kit/index.js';
import { asked, encodable, hears, here, seatHere, type Ability } from '#lib/ask/ability.js';
import { reach } from '#lib/ask/reach.js';
import { onSeat, Seat, SeatRefused, type SeatTrack } from '#lib/ask/seat.js';
import { hasEngine } from '#lib/keep/queue.svelte.js';
import type { Card, EngineTrack, Plan } from '#lib/keep/types.js';
import { pictureSize } from '#lib/say/says.js';
import { onBox } from '#lib/tv/bridge.js';

type Refused = { failed: (detail: string, status?: number) => void };
type Subtitle = { url: string; lang: string; label: string };

/** What the engine is doing, in one shape whoever plays. */
type Now = {
	position: number;
	duration: number;
	playing: boolean;
	ended: boolean;
	audio: EngineTrack[];
	text: EngineTrack[];
	decoder: string;
	dropped: number;
	picture: string;
	stalls?: number;
	bandwidth?: number;
	rate?: number;
	/** already in words, said once per change */
	error?: string;
};

/** A player that is not this page: the television's wrapper, or a seat's mpv.
 *  `false` from a command is a refusal already said. */
interface Drive {
	place(): Ability;
	canVideo(codec: string, width: number, height: number, depth: number | null): boolean;
	pictures(place: Ability): Promise<string[]>;
	play(url: string, at: number, subs: Subtitle[], audio: string, text: string, frameRate: number, title: string): boolean;
	toggle(): void;
	seek(at: number): boolean;
	stop(): void;
	captionsUp(raised: boolean): void;
	chooseAudio(index: number): void;
	chooseText(index: number | null): void;
	/** null while there is nothing to read; only `error` where it failed before playing */
	look(): Now | { error: string } | null;
	/** whether the picture is drawn behind this page, which has to get out of its way */
	behind: boolean;
	release(): void;
}

class OnBox implements Drive {
	behind = true;
	#failed: (detail: string) => void;

	constructor(failed: (detail: string) => void) {
		this.#failed = failed;
	}

	#ask(asking: (box: NonNullable<Window['opusTv']>) => void): boolean {
		return onBox((box) => {
			asking(box);
			return true;
		}, this.#failed) ?? false;
	}

	place() {
		return here();
	}

	canVideo(codec: string, width: number, height: number) {
		return onBox((box) => box.canVideo(codec, width, height), this.#failed) === true;
	}

	pictures(place: Ability) {
		return encodable(place);
	}

	play(url: string, at: number, subs: Subtitle[], audio: string, text: string, frameRate: number) {
		return this.#ask((box) => box.play(url, at, JSON.stringify(subs), audio, text, frameRate));
	}

	toggle() {
		this.#ask((box) => box.toggle());
	}

	seek(at: number) {
		return this.#ask((box) => box.seek(at));
	}

	stop() {
		this.#ask((box) => box.stop());
	}

	captionsUp(raised: boolean) {
		this.#ask((box) => box.captionsUp(raised));
	}

	chooseAudio(index: number) {
		this.#ask((box) => box.chooseAudio(index));
	}

	chooseText(index: number | null) {
		this.#ask((box) => box.chooseText(index ?? -1));
	}

	/** Asked on a clock rather than reported: the engine draws on a surface and
	 *  knows nothing about this page, and one crossing per look is cheaper than
	 *  one per field. */
	look(): Now | null {
		const raw = onBox((box) => box.state(), this.#failed);
		if (!raw) return null;
		const now = JSON.parse(raw) as Omit<Now, 'error'> & { error?: string };
		// no player behind the engine — between two films, or while the panel
		// changes mode — answers {}, and its undefined position is not a place
		// in the film to report to the server
		if (typeof now.position !== 'number') return null;
		return { ...now, error: now.error ? t('play.engineFailed', { detail: now.error }) : undefined };
	}

	release() {}
}

/** A Ponistra OS seat: mpv over the whole screen, this page left as its remote. */
class OnSeat implements Drive {
	behind = false;
	#seat: Seat;
	#gone = false;

	constructor(seat: Seat) {
		this.#seat = seat;
	}

	place() {
		return seatHere(this.#seat.ability);
	}

	canVideo(codec: string, width: number, height: number, depth: number | null) {
		return this.#seat.decodes(codec, width, height, depth);
	}

	/** what a re-encode may come in: only what the GPU says it decodes */
	async pictures() {
		return ['hevc', 'h264'].filter((codec) => this.#seat.decodes(codec, 1920, 1080, 8));
	}

	play(url: string, at: number, subs: Subtitle[], audio: string, text: string, _frameRate: number, title: string) {
		this.#seat.open(url, at, title, subs.map((sub) => ({ url: sub.url, lang: sub.lang, title: sub.label })), audio, text);
		return true;
	}

	toggle() {
		this.#seat.toggle();
	}

	seek(at: number) {
		this.#seat.seek(at);
		return true;
	}

	stop() {
		this.#seat.stop();
	}

	captionsUp() {}

	chooseAudio(index: number) {
		this.#seat.audio(index);
	}

	chooseText(index: number | null) {
		this.#seat.subtitle(index ?? 0);
	}

	look(): Now | { error: string } | null {
		const seat = this.#seat;
		const error = seat.fault
			? seat.fault.code === 'decode_software'
				? t('play.seatSoftware', { codec: seat.fault.message })
				: t('play.engineFailed', { detail: seat.fault.message || seat.fault.code })
			: seat.lost
				? t('play.seatLost')
				: undefined;
		const now = seat.now;
		if (!now) return error ? { error } : null;
		const listed = (type: SeatTrack['type']) =>
			now.tracks
				.filter((track) => track.type === type)
				.map((track) => ({
					index: track.id,
					lang: track.lang,
					label: track.title || track.lang.toUpperCase(),
					channels: null,
					codec: track.codec,
					chosen: track.selected
				}));
		return {
			position: now.position,
			duration: now.duration,
			playing: now.state === 'playing',
			ended: Boolean(seat.ended) && !error,
			audio: listed('audio'),
			text: listed('sub'),
			decoder: now.hwdec,
			dropped: 0,
			picture: '',
			error
		};
	}

	release() {
		if (this.#gone) return;
		this.#gone = true;
		this.#seat.close();
	}
}

export class FilmEngine {
	// When the box plays for itself the picture is drawn behind this page and
	// everything above it stays exactly what it was — one transport, not two.
	on = $state(false);
	at = $state(0);
	// A box that cannot render the film's sound is handed a stream the server
	// rebuilt around it, and a rebuilt stream cannot be sought inside: it is
	// started again at the new place, and its clock counts from there.
	rebuilt = $state(false);
	from = $state(0);
	length = $state(0);
	playing = $state(false);
	audio = $state<EngineTrack[]>([]);
	text = $state<EngineTrack[]>([]);
	decoder = $state('');
	dropped = $state(0);
	picture = $state('');
	// times the film stopped to wait for data since the box started, and what
	// the box measured its own film arriving at
	stalls = $state(0);
	bandwidth = $state(0);
	// the panel's refresh rate, in Hz
	rate = $state(0);

	#query = '';
	#pass = '';
	#prefix = '';
	#failed: (detail: string) => void;
	#said = '';
	#drive: Drive | null = null;

	/** `failed` is where a refusal is said: while a film is on the engine the
	 *  page is hidden behind it, and a toast would be said to nobody. */
	constructor(failed: (detail: string) => void) {
		this.#failed = failed;
	}

	/** Whether a player other than this page takes the film: the television's
	 *  wrapper, or the machine's own on a Ponistra OS seat. A seat whose bridge
	 *  does not answer, or answers without saying what it decodes, is said as a
	 *  failure and plays nothing; the page never takes the film over quietly. */
	async take(): Promise<boolean> {
		if (this.#drive) return true;
		if (hasEngine()) {
			this.#drive = new OnBox(this.#failed);
			return true;
		}
		if (!(await onSeat())) return false;
		try {
			this.#drive = new OnSeat(await Seat.connect());
		} catch (why) {
			const silent = why instanceof SeatRefused && why.why === 'silent';
			this.#failed(t(silent ? 'play.seatSilent' : 'play.seatUnreachable'));
		}
		return true;
	}

	/** `slower` is a connection already known to be no faster than this, in
	 *  kbit/s: the film is planned again for it instead of measuring. */
	async plan(card: Card, audio: number, refused: Refused, slower?: number): Promise<{ plan: Plan; audio: number } | null> {
		const drive = this.#drive;
		if (!drive) return null;
		const base = `/api/play/${card.kind}/${card.id}`;
		const place = drive.place();
		const [pass, native, measured] = await Promise.all([
			request<{ prefix: string; ticket: string }>(`${base}/ticket`, {}, refused),
			request<Plan>(withLang(`${base}/plan?${asked(place, { native: true, canDecode: true })}`), {}, refused),
			slower ?? reach()
		]);
		if (!pass || !native) return null;
		this.#prefix = pass.prefix;
		this.#pass = `ticket=${encodeURIComponent(pass.ticket)}`;
		const track = native.audio.find((a) => a.index === audio) ?? native.audio[0];
		const source = native.source;
		const hasVideo = drive.canVideo(source.video_codec ?? '', source.width ?? 0, source.height ?? 0, source.depth);
		const pictures = await drive.pictures(place);
		if (source.dv_profile === 5) {
			for (const codec of ['dvhe.05', 'hevc.hdr10']) {
				if (drive.canVideo(codec, source.width ?? 0, source.height ?? 0, source.depth)) pictures.push(codec);
			}
		}
		// Sound is the one thing a box can be unable to render while decoding the
		// picture perfectly. What it CAN render travels with the request, so the
		// server rebuilds around the box rather than around an assumption: a 7.1
		// track came out of the room as a pair of speakers for as long as nobody
		// said what else this box would accept.
		const hasAudio = hears(place, track?.codec ?? '', track?.channels ?? 0);
		const chosen = track?.index ?? 0;
		this.#query = asked(place, {
			canDecode: hasVideo,
			audio: chosen,
			native: true,
			rebuildAudio: !hasAudio,
			reach: measured,
			decodes: pictures
		});
		const made = await request<Plan>(withLang(`${base}/plan?${this.#query}`), {}, refused);
		if (!made) return null;
		this.rebuilt = made.mode !== 'direct';
		return { plan: made, audio: chosen };
	}

	start(plan: Plan, at: number): boolean {
		if (!this.#drive) return false;
		const from = this.rebuilt ? Math.floor(at) : 0;
		const rebase = this.rebuilt ? `&t=${from}${plan.mode === 'remux' ? '&snap=1' : ''}` : '';
		// The catalogue went and found the Croatian subtitle and put it beside the
		// file, so the tracks worth offering are not only the ones the container
		// happens to hold. The engine is told about both.
		const tracks = plan.subtitles.map((sub) => ({
			url: `${location.origin}${this.#prefix}subs/${sub.id}.vtt?${this.#pass}${rebase}`,
			lang: sub.lang,
			label: sub.lang.toUpperCase() + (sub.forced ? ` · ${t('play.forced')}` : '')
		}));
		this.from = from;
		this.at = this.rebuilt ? 0 : at;
		return this.#drive.play(
			`${location.origin}${this.#prefix}stream?${this.#query}&${this.#pass}${this.rebuilt ? `&t=${from}` : ''}`,
			this.rebuilt ? 0 : at,
			tracks,
			plan.preferred?.audio ?? '',
			plan.preferred?.subtitle ?? '',
			plan.source?.frame_rate ?? 0,
			plan.title
		);
	}

	seek(plan: Plan, at: number) {
		if (this.rebuilt) {
			this.start(plan, at);
			return;
		}
		if (this.#drive?.seek(at)) this.at = at;
	}

	chooseAudio(plan: Plan, index: number, at: number) {
		if (!this.rebuilt) {
			this.#drive?.chooseAudio(index);
			return;
		}
		this.#query = this.#query.replace(/audio=\d+/, `audio=${index}`);
		this.start(plan, at);
	}

	chooseText(index: number | null) {
		this.#drive?.chooseText(index);
	}

	toggle() {
		this.#drive?.toggle();
	}

	stop() {
		this.#drive?.stop();
	}

	/** Let go of whoever plays: a seat's mpv is quit when its bridge closes. */
	release() {
		this.#drive?.release();
		this.#drive = null;
	}

	captionsUp(raised: boolean) {
		this.#drive?.captionsUp(raised);
	}

	/** What the engine is doing now, and whether the film has come to its end. */
	look(): boolean {
		const now = this.#drive?.look();
		if (!now) return false;
		if (now.error !== this.#said && now.error) this.#failed(now.error);
		this.#said = now.error ?? '';
		if (!('position' in now)) return false;
		this.at = now.position;
		this.length = now.duration;
		this.playing = now.playing;
		this.audio = now.audio ?? [];
		this.text = now.text ?? [];
		this.decoder = now.decoder ?? '';
		this.dropped = now.dropped ?? 0;
		const [width, height] = (now.picture ?? '').split('×').map(Number);
		this.picture = width && height ? pictureSize(width, height) : '';
		this.stalls = now.stalls ?? 0;
		this.bandwidth = now.bandwidth ?? 0;
		this.rate = now.rate ?? 0;
		return now.ended;
	}

	/** The page has to be see-through for the picture behind it to be seen, and
	 *  see-through means the library is still there — posters showing through a
	 *  film. What is not the film gets out of the way for as long as one is on.
	 *  A seat's mpv draws over the page instead, which stays as it is.
	 *
	 *  Set here rather than in a stylesheet: the document's own background is
	 *  painted by rules that belong to every module, and a component reaching
	 *  past its own scope to argue with them is a specificity contest it can
	 *  quietly lose. It lost — an opaque body over a film that was playing the
	 *  whole time. */
	uncover(stage: HTMLElement | null): () => void {
		if (!this.#drive?.behind) return () => {};
		const body = document.body;
		const was = { background: body.style.background, overflow: body.style.overflow };
		body.style.background = 'transparent';
		body.style.overflow = 'hidden';
		const covered = [...body.children].map((node) => {
			const el = node as HTMLElement;
			const before = el.style.visibility;
			el.style.visibility = 'hidden';
			return [el, before] as const;
		});
		if (stage) stage.style.visibility = 'visible';
		return () => {
			body.style.background = was.background;
			body.style.overflow = was.overflow;
			for (const [el, before] of covered) el.style.visibility = before;
			if (stage) stage.style.visibility = '';
		};
	}
}
