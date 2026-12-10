// @vitest-environment happy-dom
import { afterEach, beforeEach, expect, test, vi } from 'vitest';
import { BRIDGE, onSeat, Seat, SeatRefused } from './seat.js';
import { FakeBridge, ABLE } from './seat.fake.js';

beforeEach(() => FakeBridge.install());
afterEach(() => {
	vi.unstubAllGlobals();
	vi.useRealTimers();
});

test('only a page let onto the loopback address without asking is on a seat', async () => {
	vi.stubGlobal('navigator', { permissions: { query: async () => ({ state: 'granted' }) } });
	expect(await onSeat()).toBe(true);
	vi.stubGlobal('navigator', { permissions: { query: async () => ({ state: 'prompt' }) } });
	expect(await onSeat()).toBe(false);
	vi.stubGlobal('navigator', { permissions: { query: async () => { throw new TypeError('unknown'); } } });
	expect(await onSeat()).toBe(false);
});

test('the seat is there once the bridge has said what it decodes', async () => {
	const seat = await Seat.connect();
	expect(FakeBridge.last!.url).toBe(BRIDGE);
	expect(seat.ability).toEqual(ABLE);
});

test('a bridge that connects and never says what it decodes is refused, not guessed at', async () => {
	FakeBridge.silent = true;
	await expect(Seat.connect(BRIDGE, 50)).rejects.toEqual(new SeatRefused('silent'));
	expect(FakeBridge.last!.closed).toBe(true);
});

test('a bridge that half says it is refused', async () => {
	FakeBridge.ability = { event: 'ability', video: [{ codec: 'hevc' }], hdr: false, channels: 2 };
	await expect(Seat.connect(BRIDGE, 50)).rejects.toEqual(new SeatRefused('silent'));
});

test('no bridge at all is unreachable', async () => {
	FakeBridge.refuse = true;
	await expect(Seat.connect(BRIDGE, 50)).rejects.toEqual(new SeatRefused('unreachable'));
});

test('the GPU decodes a picture of its codec, depth and size, and nothing of unknown depth', async () => {
	const seat = await Seat.connect();
	expect(seat.decodes('hevc', 3840, 2160, 10)).toBe(true);
	expect(seat.decodes('HEVC', 1920, 1080, 8)).toBe(true);
	expect(seat.decodes('h264', 3840, 2160, 8)).toBe(true);
	expect(seat.decodes('h264', 1920, 1080, 10)).toBe(false);
	expect(seat.decodes('av1', 1920, 1080, 8)).toBe(false);
	expect(seat.decodes('hevc', 8192, 8192, 10)).toBe(false);
	expect(seat.decodes('hevc', 1920, 1080, null)).toBe(false);
});

test('a film opens with its subtitles, and the profile’s languages are picked once mpv lists the tracks', async () => {
	const seat = await Seat.connect();
	const bridge = FakeBridge.last!;
	seat.open('https://opus/stream', 120, 'Film', [{ url: 'https://opus/subs/4.vtt', lang: 'hrv', title: 'HRV' }], 'eng', 'hrv');
	expect(bridge.sent[0]).toEqual({
		cmd: 'open', url: 'https://opus/stream', start: 120, title: 'Film',
		subtitles: [{ url: 'https://opus/subs/4.vtt', lang: 'hrv', title: 'HRV' }]
	});
	bridge.state({
		tracks: [
			{ id: 1, type: 'audio', lang: 'deu', title: '', codec: 'truehd', selected: true },
			{ id: 2, type: 'audio', lang: 'eng', title: '', codec: 'ac3', selected: false },
			{ id: 1, type: 'sub', lang: 'hrv', title: 'HRV', codec: 'webvtt', selected: false }
		]
	});
	expect(bridge.sent.slice(1)).toEqual([{ cmd: 'audio', track: 2 }, { cmd: 'subtitle', track: 1 }]);
	bridge.state({});
	expect(bridge.sent).toHaveLength(3);
});

test('pause and resume follow what mpv says it is doing', async () => {
	const seat = await Seat.connect();
	const bridge = FakeBridge.last!;
	bridge.state({ state: 'playing' });
	seat.toggle();
	bridge.state({ state: 'paused' });
	seat.toggle();
	seat.seek(600);
	seat.subtitle(0);
	expect(bridge.sent).toEqual([{ cmd: 'pause' }, { cmd: 'resume' }, { cmd: 'seek', position: 600 }, { cmd: 'subtitle', track: 0 }]);
});

test('software decoding is a fault, and the stop after it does not end the film over it', async () => {
	const seat = await Seat.connect();
	const bridge = FakeBridge.last!;
	bridge.say({ event: 'error', code: 'decode_software', message: 'vc1' });
	bridge.say({ event: 'ended', reason: 'stop' });
	expect(seat.fault).toEqual({ code: 'decode_software', message: 'vc1' });
	expect(seat.ended).toBe('');
});

test('the end of a film and its window closed on the machine both end it; a refused command does not fault', async () => {
	const seat = await Seat.connect();
	const bridge = FakeBridge.last!;
	bridge.say({ event: 'error', code: 'bad_request', message: 'unknown cmd' });
	expect(seat.fault).toBeNull();
	bridge.say({ event: 'ended', reason: 'quit' });
	expect(seat.ended).toBe('quit');
});

test('a bridge that closes under the film is lost; one we close is not', async () => {
	const seat = await Seat.connect();
	FakeBridge.last!.drop(4000);
	expect(seat.lost).toBe(true);
	const mine = await Seat.connect();
	mine.close();
	expect(mine.lost).toBe(false);
	expect(FakeBridge.last!.closed).toBe(true);
});
