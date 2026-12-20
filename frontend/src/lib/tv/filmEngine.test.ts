// @vitest-environment happy-dom
import { afterEach, beforeEach, expect, test, vi } from 'vitest';
import { FilmEngine } from './filmEngine.svelte.js';
import { FakeBridge } from '#lib/ask/seat.fake.js';
import { t } from '#lib/i18n/index.js';
import type { Card, Plan } from '#lib/keep/types.js';

const card: Card = { kind: 'movie', id: 105, title: 'Film', image: null, backdrop: null, state: 'complete', overview: '' };
let asked: string[] = [];
let source: Plan['source'];

function plan(mode: Plan['mode']): Plan {
	return {
		mode, title: 'Film', duration_s: 7200, chapters: [],
		audio: [{ index: 1, lang: 'eng', codec: 'truehd', channels: 8 }],
		subtitles: [{ id: 4, lang: 'hrv', forced: false }],
		preferred: { audio: 'eng', subtitle: 'hrv' },
		source
	} as unknown as Plan;
}

beforeEach(() => {
	FakeBridge.install();
	asked = [];
	source = { container: 'mkv', video_codec: 'hevc', width: 3840, height: 2160, frame_rate: 24, depth: 10, hdr: true };
	vi.stubGlobal('navigator', { ...navigator, permissions: { query: async () => ({ state: 'granted' }) } });
	vi.stubGlobal('fetch', async (url: RequestInfo | URL) => {
		const address = String(url);
		asked.push(address);
		const data = address.endsWith('/ticket')
			? { prefix: '/api/play/movie/105/', ticket: 'abc' }
			: address.includes('/reach')
				? new ArrayBuffer(8)
				: plan(address.includes('can_decode=1&') && !address.includes('rebuild_audio=1') ? 'direct' : 'transcode');
		return new Response(JSON.stringify(data), { headers: { 'Content-Type': 'application/json' } });
	});
});

afterEach(() => {
	vi.unstubAllGlobals();
});

async function seated() {
	const said: string[] = [];
	const engine = new FilmEngine((detail) => said.push(detail));
	expect(await engine.take()).toBe(true);
	return { engine, said, bridge: FakeBridge.last! };
}

test('a picture the GPU decodes goes to the seat untouched, its sound as it is', async () => {
	const { engine } = await seated();
	const taken = await engine.plan(card, 1, { failed: () => {} }, 50_000);
	expect(taken?.plan.mode).toBe('direct');
	const last = asked.filter((address) => address.includes('/plan?')).at(-1)!;
	expect(last).toContain('can_decode=1&');
	expect(last).toContain('native=1');
	expect(last).toContain('rebuild_audio=0');
	expect(last).toContain('channels=2');
	expect(decodeURIComponent(last)).toContain('truehd');
	expect(last).toContain('decodes=hevc,h264');
	expect(engine.rebuilt).toBe(false);
});

test('a picture of unknown depth goes to the server’s encoder rather than being guessed at', async () => {
	source = { ...source, depth: null };
	const { engine } = await seated();
	const taken = await engine.plan(card, 1, { failed: () => {} }, 50_000);
	expect(asked.filter((address) => address.includes('/plan?')).at(-1)).toContain('can_decode=0&');
	expect(taken?.plan.mode).toBe('transcode');
	expect(engine.rebuilt).toBe(true);
});

test('the film opens on the seat with the catalogue’s subtitles and the profile’s languages', async () => {
	const { engine, bridge } = await seated();
	const taken = await engine.plan(card, 1, { failed: () => {} }, 50_000);
	expect(engine.start(taken!.plan, 300)).toBe(true);
	const open = bridge.sent[0] as { cmd: string; url: string; start: number; title: string; subtitles: unknown[] };
	expect(open.cmd).toBe('open');
	expect(open.url).toMatch(/^http.*\/api\/play\/movie\/105\/stream\?.*ticket=abc$/);
	expect(open.start).toBe(300);
	expect(open.title).toBe('Film');
	expect(open.subtitles).toEqual([
		{ url: expect.stringMatching(/\/api\/play\/movie\/105\/subs\/4\.vtt\?ticket=abc$/), lang: 'hrv', title: 'HRV' }
	]);
	bridge.state({
		position: 301, duration: 7200, tracks: [
			{ id: 1, type: 'audio', lang: 'eng', title: 'TrueHD 7.1', codec: 'truehd', selected: true },
			{ id: 1, type: 'sub', lang: 'hrv', title: 'HRV', codec: 'webvtt', selected: true }
		]
	});
	expect(engine.look()).toBe(false);
	expect(engine.at).toBe(301);
	expect(engine.playing).toBe(true);
	expect(engine.decoder).toBe('vaapi');
	expect(engine.audio).toEqual([{ index: 1, lang: 'eng', label: 'TrueHD 7.1', channels: null, codec: 'truehd', chosen: true }]);
	expect(engine.text.map((sub) => sub.index)).toEqual([1]);
	engine.chooseText(null);
	expect(bridge.sent.at(-1)).toEqual({ cmd: 'subtitle', track: 0 });
});

test('software decoding is said once on the film screen and does not close it', async () => {
	const { engine, said, bridge } = await seated();
	const taken = await engine.plan(card, 1, { failed: () => {} }, 50_000);
	engine.start(taken!.plan, 0);
	bridge.say({ event: 'error', code: 'decode_software', message: 'hevc' });
	bridge.say({ event: 'ended', reason: 'stop' });
	expect(engine.look()).toBe(false);
	expect(engine.look()).toBe(false);
	expect(said).toEqual([t('play.seatSoftware', { codec: 'hevc' })]);
});

test('a film that ends, or whose window is closed on the machine, closes', async () => {
	const { engine, bridge } = await seated();
	bridge.state({ position: 7199, duration: 7200 });
	bridge.say({ event: 'ended', reason: 'eof' });
	expect(engine.look()).toBe(true);
});

test('a bridge lost under the film is said', async () => {
	const { engine, said, bridge } = await seated();
	bridge.state({ position: 10 });
	bridge.drop(4000);
	engine.look();
	expect(said).toEqual([t('play.seatLost')]);
});

test('a seat whose bridge says nothing about its GPU plays nothing and says so', async () => {
	FakeBridge.silent = true;
	vi.useFakeTimers();
	const said: string[] = [];
	const engine = new FilmEngine((detail) => said.push(detail));
	const taking = engine.take();
	await vi.advanceTimersByTimeAsync(3000);
	vi.useRealTimers();
	expect(await taking).toBe(true);
	expect(said).toEqual([t('play.seatSilent')]);
	expect(await engine.plan(card, 1, { failed: () => {} }, 50_000)).toBeNull();
	expect(asked).toEqual([]);
});

test('a page not let onto the machine is no seat, and the browser plays', async () => {
	vi.stubGlobal('navigator', { ...navigator, permissions: { query: async () => ({ state: 'prompt' }) } });
	const engine = new FilmEngine(() => {});
	expect(await engine.take()).toBe(false);
	expect(FakeBridge.last).toBeNull();
});

test('letting go closes the bridge, and the page is left as it is under mpv', async () => {
	const { engine, bridge } = await seated();
	document.body.innerHTML = '<main></main>';
	const restore = engine.uncover(null);
	expect((document.body.firstElementChild as HTMLElement).style.visibility).toBe('');
	restore();
	engine.release();
	expect(bridge.closed).toBe(true);
});

test('HEVC alone does not advertise Dolby Vision profile 5', async () => {
	source = { ...source, dv_profile: 5 };
	const { engine } = await seated();
	await engine.plan(card, 1, { failed: () => {} }, 50_000);
	const last = asked.filter((address) => address.includes('/plan?')).at(-1)!;
	expect(last).toContain('decodes=hevc,h264');
	expect(last).not.toContain('dvhe.05');
});
