// A Ponistra OS player bridge that speaks the contract (agent/API.md, Player,
// with W5.1's `ability` and `open.subtitles`), for tests.
import { vi } from 'vitest';
import type { SeatAbility } from './seat.js';

export const ABLE: SeatAbility = {
	video: [
		{ codec: 'h264', depth: 8, width: 4096, height: 2304 },
		{ codec: 'hevc', depth: 10, width: 8192, height: 4352 }
	],
	hdr: true,
	channels: 2
};

export class FakeBridge extends EventTarget {
	static OPEN = 1;
	static last: FakeBridge | null = null;
	static silent = false;
	static refuse = false;
	static ability: Record<string, unknown> = { event: 'ability', ...ABLE };

	static install() {
		FakeBridge.last = null;
		FakeBridge.silent = false;
		FakeBridge.refuse = false;
		FakeBridge.ability = { event: 'ability', ...ABLE };
		vi.stubGlobal('WebSocket', FakeBridge);
	}

	readyState = 0;
	sent: Record<string, unknown>[] = [];
	closed = false;

	constructor(readonly url: string) {
		super();
		FakeBridge.last = this;
		queueMicrotask(() => {
			if (FakeBridge.refuse) {
				this.dispatchEvent(new Event('error'));
				this.drop(1006);
				return;
			}
			this.readyState = 1;
			this.dispatchEvent(new Event('open'));
			if (!FakeBridge.silent) this.say(FakeBridge.ability);
		});
	}

	send(raw: string) {
		this.sent.push(JSON.parse(raw));
	}

	close() {
		this.closed = true;
		this.drop(1000);
	}

	say(message: Record<string, unknown>) {
		this.dispatchEvent(new MessageEvent('message', { data: JSON.stringify(message) }));
	}

	state(fields: Record<string, unknown>) {
		this.say({
			event: 'state', state: 'playing', position: 0, duration: 0, volume: 100, mute: false,
			hwdec: 'vaapi', tracks: [], ...fields
		});
	}

	drop(code: number) {
		if (this.readyState === 3) return;
		this.readyState = 3;
		this.dispatchEvent(new CloseEvent('close', { code }));
	}
}
