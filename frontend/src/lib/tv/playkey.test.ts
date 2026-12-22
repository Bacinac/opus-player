import { afterEach, describe, expect, test } from 'vitest';
import { playKey } from './playkey';
import { queue, type QueueTrack } from '#lib/keep/queue.svelte.js';
import { shown } from '#lib/keep/tvPhoto.svelte.js';

const track = (id: number): QueueTrack => ({
	id,
	position: id,
	title: `t${id}`,
	artist: 'Haustor',
	album: 'Haustor',
	cover_url: null,
	duration_s: 200
});

const press = (key: string) => ({ key, preventDefault() {} }) as KeyboardEvent;

afterEach(() => {
	queue.clear();
	shown.close();
	shown.video = null;
});

/** A recording a phone sent, as the viewer hands its element over. */
function recording(paused: boolean) {
	const video = { paused, currentTime: 30, play() { this.paused = false; return Promise.resolve(); }, pause() { this.paused = true; } };
	shown.photo = { id: 'ab12', kind: 'video', taken_at: null, dated: '', w: null, h: null, hash: null,
		ready: true, undecodable: false, turn: 0 };
	shown.video = video as unknown as HTMLVideoElement;
	return video;
}

describe('the remote keys', () => {
	test('stop stops a record the box itself is not playing', () => {
		queue.play([track(1), track(2)]);
		playKey(press('MediaStop'));
		// the DAC is a player in another room: no media session holds this key,
		// so the page is the only thing that can answer it
		expect(queue.current).toBe(null);
	});

	test('pause and play are the record, not a shelf', () => {
		queue.play([track(1)]);
		playKey(press('MediaPause'));
		expect(queue.playing).toBe(false);
		playKey(press('MediaPlay'));
		expect(queue.playing).toBe(true);
	});

	test('a recording sent here takes play and pause, not the shelf behind it', () => {
		const video = recording(false);
		playKey(press('MediaPlayPause'));
		expect(video.paused).toBe(true);
		playKey(press('MediaPlay'));
		expect(video.paused).toBe(false);
		playKey(press('MediaRewind'));
		expect(video.currentTime).toBe(20);
		expect(queue.current).toBe(null);
	});

	test('stop puts a recording away', () => {
		recording(false);
		playKey(press('MediaStop'));
		expect(shown.photo).toBe(null);
	});

	test('a key nothing is playing for is left alone', () => {
		playKey(press('MediaStop'));
		expect(queue.current).toBe(null);
	});
});
