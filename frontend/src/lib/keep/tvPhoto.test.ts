import { afterEach, describe, expect, test, vi } from 'vitest';
import { queue, type QueueTrack } from './queue.svelte';
import { shown } from './tvPhoto.svelte';

const track: QueueTrack = {
	id: 1,
	position: 1,
	title: 'Ena',
	artist: 'Haustor',
	album: 'Haustor',
	cover_url: null,
	duration_s: 200
};

const about = (kind: string) => ({
	id: 'ab12',
	kind,
	taken_at: null,
	dated: '',
	w: 1280,
	h: 720,
	hash: null,
	ready: true,
	undecodable: false,
	turn: 0
});

/** The library's answer about the picture, and every other door saying yes. */
function answering(kind: string, video = 200) {
	const asked: string[] = [];
	vi.stubGlobal('fetch', async (url: string) => {
		asked.push(url);
		if (url.startsWith('/api/photos/')) return Response.json(about(kind));
		return Response.json(video === 200 ? { ok: true } : { detail: 'the receiver did not answer' }, { status: video });
	});
	return asked;
}

afterEach(() => {
	shown.close();
	queue.clear();
	vi.unstubAllGlobals();
});

describe('a picture a phone sends', () => {
	test('a photograph leaves the radio playing under it', async () => {
		const asked = answering('image');
		queue.play([track]);
		await shown.open('ab12');
		expect(shown.photo?.kind).toBe('image');
		expect(asked).not.toContain('/api/tv/video');
		expect(queue.current?.id).toBe(1);
	});

	test('a recording turns the receiver to the box and stops what was playing', async () => {
		const asked = answering('video');
		queue.play([track]);
		await shown.open('ab12');
		expect(shown.photo?.kind).toBe('video');
		expect(asked).toContain('/api/tv/video');
		expect(queue.current).toBe(null);
	});

	test('a receiver that does not answer still lets the recording be seen', async () => {
		answering('video', 502);
		await shown.open('ab12');
		expect(shown.photo?.kind).toBe('video');
	});

	test('a recording put away while the receiver turns does not come back', async () => {
		answering('video');
		const opening = shown.open('ab12');
		shown.close();
		await opening;
		expect(shown.photo).toBe(null);
	});
});
