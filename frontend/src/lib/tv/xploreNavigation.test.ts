// @vitest-environment happy-dom
import { expect, test, vi } from 'vitest';
import { mount, tick, unmount } from 'svelte';
import { at, draw, focused } from '#lib/tvui/testing.js';
import { goBack } from '#lib/keep/back.svelte.js';
import { arrows } from './spatial.svelte';
import Xplore from './Xplore.svelte';

vi.mock('$app/state', () => ({ page: { url: new URL('http://tv.test/tv') } }));
vi.mock('#lib/keep/surface.svelte.js', () => ({ surface: { isTv: true } }));
vi.mock('#lib/keep/hero.svelte.js', () => ({ hero: { wake() {}, forget() {}, hush() {} } }));

test('the remote can walk down the date picker and open an event on another day', async () => {
	draw('<main></main>');
	const now = Math.floor(Date.now() / 1000);
	const calls: string[] = [];
	const launch = vi.fn(async () => {});
	const stop = arrows();
	vi.stubGlobal('fetch', async (input: string) => {
		const path = String(input);
		calls.push(path);
		const data = path.includes('channels') ? { channels: [{ id: 2, name: 'Channel' }], group: 17 }
			: path.includes('schedule') ? { schedule: [{ id: 80 + calls.filter((path) => path.includes('schedule')).length, channel: 2, name: 'Show',
				description: '', start: now - 60, end: now + 60 }] } : { now: {} };
		return new Response(JSON.stringify(data), { headers: { 'Content-Type': 'application/json' } });
	});
	const screen = mount(Xplore, { target: at('main'), props: { stars: [], opening: false, launch, toggle: vi.fn() } });
	try {
		await vi.waitFor(() => expect(at('[data-key="2"]')).toBeTruthy());
		at('.picks button:nth-child(3)').click();
		await tick();
		at('[data-key="2"]').click();
		await vi.waitFor(() => expect(at('[data-key="81"]')).toBeTruthy());
		at('.day button').click();
		await tick();
		const dates = Array.from(document.querySelectorAll<HTMLElement>('.day [data-choice]'));
		expect(dates).toHaveLength(8);
		dates.forEach((date, index) => { date.dataset.box = `100 ${50 + 40 * index} 150 30`; });
		dates[0].focus();
		window.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowDown', cancelable: true }));
		expect(focused()).toBe(dates[1]);
		dates[1].click();
		await vi.waitFor(() => expect(at('[data-key="82"]')).toBeTruthy());
		const requests = calls.filter((path) => path.includes('schedule'));
		expect(requests).toHaveLength(2);
		expect(requests[0]).not.toBe(requests[1]);
		at('[data-key="82"]').click();
		expect(launch).toHaveBeenCalledWith({ action: 'a1Play', type: 'EVENT', asset: 82 });
	} finally {
		stop();
		await unmount(screen);
		vi.unstubAllGlobals();
	}
});

test('right opens the side controls on any row and Back keeps live tuning on that row', async () => {
	draw('<main></main>');
	const now = Math.floor(Date.now() / 1000);
	const launch = vi.fn(async () => {});
	const stop = arrows();
	const stations = Array.from({ length: 8 }, (_, id) => ({ id: id + 1, name: 'Channel ' + (id + 1) }));
	vi.stubGlobal('fetch', async (input: string) => {
		const path = String(input);
		const data = path.includes('channels') ? { channels: stations, group: 17 }
			: path.includes('schedule') ? { schedule: [{ id: 82, channel: 6, name: 'Show',
				description: '', start: now - 60, end: now + 60 }] }
			: { now: { '6': 'News' }, upcoming: { '6': [{ name: 'Weather', start: now + 60 }] } };
		return Response.json(data);
	});
	const screen = mount(Xplore, { target: at('main'), props: { stars: [], opening: false, launch, toggle: vi.fn() } });
	const press = (key: string) => focused()?.dispatchEvent(new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true }));
	try {
		await vi.waitFor(() => expect(at('[data-key="6"]')).toBeTruthy());
		const row = at('[data-key="6"]');
		row.dataset.box = '0 420 300 44';
		row.focus();
		await tick();
		const guide = at('.actions button');
		guide.dataset.box = '400 190 120 40';
		press('ArrowRight');
		expect(focused()).toBe(guide);
		press('ArrowLeft');
		expect(focused()).toBe(row);
		await vi.waitFor(() => expect(at('.aside').textContent).toContain('Weather'));
		expect(row.textContent).toContain('News');
		press('ArrowRight');
		focused()?.click();
		await vi.waitFor(() => expect(at('[data-key="82"]')).toBeTruthy());
		expect(goBack()).toBe(true);
		await tick();
		expect(focused()).toBe(at('[data-key="6"]'));
		focused()?.click();
		expect(launch).toHaveBeenCalledWith({ action: 'a1Play', type: 'CHANNEL', asset: 6 });
	} finally {
		stop();
		await unmount(screen);
		vi.unstubAllGlobals();
	}
});

test('a failed channel list recovers on return, and live TV works without programme data', async () => {
	draw('<main></main>');
	const launch = vi.fn(async () => {});
	let attempts = 0;
	vi.stubGlobal('fetch', async (input: string) => {
		if (String(input).includes('channels') && ++attempts > 1) {
			return Response.json({ channels: [{ id: 2, name: 'Channel' }], group: 17 });
		}
		return Response.json({ detail: 'Unavailable' }, { status: 502 });
	});
	const screen = mount(Xplore, { target: at('main'), props: { stars: [], opening: false, launch, toggle: vi.fn() } });
	try {
		await vi.waitFor(() => expect(at('[data-retry]')).toBeTruthy());
		expect(focused()).toBe(at('[data-retry]'));
		document.dispatchEvent(new Event('visibilitychange'));
		await vi.waitFor(() => expect(at('.aside [role="alert"]')).toBeTruthy());
		expect(attempts).toBe(2);
		expect(focused()).toBe(at('[data-key="2"]'));
		focused()?.click();
		expect(launch).toHaveBeenCalledWith({ action: 'a1Play', type: 'CHANNEL', asset: 2 });
	} finally {
		await unmount(screen);
		vi.unstubAllGlobals();
	}
});
