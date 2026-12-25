<script lang="ts">
	import { page } from '$app/state';
	import { replaceState } from '$app/navigation';
	import { t } from '#lib/i18n/index.js';
	import Grid from '#lib/parts/Grid.svelte';
	import { queue } from '#lib/keep/queue.svelte.js';
	import { surface } from '#lib/keep/surface.svelte.js';
	import { focusContent } from '#lib/tv/spatial.svelte.js';
	import { request, toasts } from '#lib/kit/index.js';
	import type { Card } from '#lib/keep/types.js';

	// the stations, which are the one thing here with no file behind them. They
	// are shown the way records are, because that is what they are to a person
	// standing in the room: something to put on.
	let stations = $state<Card[]>([]);

	$effect(() => {
		let active = true;
		void request<{ stations: Card[] }>('/api/radio/stations').then((got) => {
			if (!active) return;
			stations = got?.stations ?? [];
			const id = page.url.searchParams.get('station');
			if (surface.isTv && id && window.opusTv) {
				const url = new URL(page.url.href);
				url.searchParams.delete('station');
				replaceState(url, page.state);
				const station = stations.find((item) => String(item.id) === id);
				if (station) tune(station);
				else toasts.error(t('radio.unavailable'));
			}
			if (surface.isTv) setTimeout(focusContent, 0);
		});
		return () => { active = false; };
	});

	/** A station is a queue of one that never ends. Put on the same way a record
	 *  is, so it lands wherever the person has said sound should go. */
	function tune(station: Card) {
		queue.play([
			{
				id: -station.id,
				position: 1,
				title: station.title,
				artist: String(station.subtitle ?? ''),
				album: station.title,
				cover_url: station.image ?? null,
				duration_s: null,
				release_id: null,
				channels: 2,
				url: station.url ?? null,
				play_url: station.play_url ?? null,
				live: true
			}
		]);
	}
</script>

<!-- No heading of its own: the head above names this shelf and counts it, the
     same as every other shelf in the section. -->
<section class="shelf" class:tv={surface.isTv}>
	<Grid cards={stations} onpick={tune} />
</section>
