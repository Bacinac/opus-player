import { afterEach, describe, expect, it, vi } from 'vitest';
import { get } from 'svelte/store';
import { available, configured, inSection, sections, secureAddress, sorted, television, type Channel } from './television';

vi.mock('./bridge', () => ({ onBox: (read: (box: unknown) => unknown) => read(window.opusTv ?? {}) }));
afterEach(() => vi.unstubAllGlobals());

const live: Channel = { index: 0, name: 'Channel', starred: false, kind: 'live', now: '', guide: false, replay: false };

describe('TV sources', () => {
	it('does not advertise a new route to wrappers without the command', () => {
		vi.stubGlobal('window', { opusTv: { version: () => 1 } });
		expect(available()).toBe(false);
		expect(television().error).toBe('unavailable');
	});
	it('shows TV only between the first saved source and the last disconnect', () => {
		const source = { id: 'm', name: 'IPTV', guide: false, status: 'connected' };
		const call = vi.fn()
			.mockReturnValueOnce('{"sources":[]}')
			.mockReturnValueOnce('{"sources":[],"loading":true}')
			.mockReturnValueOnce(JSON.stringify({ sources: [source] }))
			.mockReturnValueOnce(JSON.stringify({ sources: [source, { ...source, id: 'other' }] }))
			.mockReturnValueOnce(JSON.stringify({ sources: [source] }))
			.mockReturnValueOnce('{"sources":[]}');
		vi.stubGlobal('window', { opusTv: { television: call } });
		television();
		expect(get(configured)).toBe(false);
		television({ action: 'add', name: 'IPTV', url: 'https://tv.test/list', guide: '' });
		expect(get(configured)).toBe(false);
		television();
		expect(get(configured)).toBe(true);
		television();
		television({ action: 'disconnect', id: 'other' });
		expect(get(configured)).toBe(true);
		television({ action: 'disconnect', id: 'm' });
		expect(get(configured)).toBe(false);
	});

	it('only sends one serialized command to the native wrapper', () => {
		const call = vi.fn(() => JSON.stringify({ sources: [], defaultId: 'a1' }));
		vi.stubGlobal('window', { opusTv: { television: call } });
		expect(available()).toBe(true);
		expect(television({ action: 'a1' }).defaultId).toBe('a1');
		expect(call).toHaveBeenCalledWith('{"action":"a1"}');
	});
	it('only shows sections with something in them', () => {
		expect(sections([])).toEqual([]);
		expect(sections([live])).toEqual(['live']);
		const full = { ...live, guide: true, replay: true, starred: true };
		const items = [full, { ...live, kind: 'vod' as const }, { ...live, kind: 'recordings' as const }];
		expect(sections(items)).toEqual(['live', 'guide', 'replay', 'recordings', 'vod', 'favorites']);
		expect(items.filter((channel) => inSection(channel, 'favorites'))).toEqual([full]);
		expect(inSection(live, 'replay')).toBe(false);
	});
	it('keeps the configured order separate from the source chooser', () => {
		const source = { name: 'Zulu', id: 'm', status: 'login' as const, guide: false };
		const original = [source, { ...source, name: 'A1', id: 'a1' }];
		expect(sorted(original)[0].id).toBe('a1');
		expect(original[0].id).toBe('m');
	});
	it('rejects local schemes, embedded passwords and malformed addresses', () => {
		expect(secureAddress('https://tv.example.org/guide.xml.gz')).toBe(true);
		for (const url of ['file:///private', 'http://example.org', 'https://me:pass@tv.test', 'no url']) {
			expect(secureAddress(url)).toBe(false);
		}
	});
});
