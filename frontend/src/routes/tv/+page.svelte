<script lang="ts">
	import { goto } from '$app/navigation';
	import { onMount, tick } from 'svelte';
	import { t, formatTime, formatDate } from '#lib/i18n/index.js';
	import { json, request } from '#lib/kit/index.js';
	import { queue } from '#lib/keep/queue.svelte.js';
	import { surface } from '#lib/keep/surface.svelte.js';
	import { onBack } from '#lib/keep/back.svelte.js';
	import { focusContent } from '#lib/tv/spatial.svelte.js';
	import Press from '#lib/tvui/Press.svelte';
	import Choose from '#lib/tvui/Choose.svelte';
	import Ledger from '#lib/tvui/Ledger.svelte';
	import Xplore from '#lib/tv/Xplore.svelte';
	import { fill } from '#lib/tvui/fill.js';
	import {
		available, television, inSection, sections, sorted,
		type Channel, type Command, type Programme, type Section, type TvState
	} from '#lib/tv/television.js';

	let snapshot = $state<TvState>();
	let selection = $state('');
	let channels = $state.raw<Channel[]>([]);
	let schedule = $state.raw<Programme[]>([]);
	let section = $state<Section>('live');
	let station = $state<Channel>();
	let amount = $state(60);
	let issue = $state('');
	let opening = $state(false);
	let alive = false;
	let now = $state(Date.now() / 1000);
	let sources = $derived(sorted(snapshot?.sources ?? []));
	let source = $derived(sources.find((s) => s.id === selection));
	let options = $derived(sections(channels));
	let visible = $derived(channels.filter((channel) => inSection(channel, section)));
	let shows = $derived(schedule.filter((show) => section === 'replay' ? show.replay : show.end > now));
	let revision = $derived(snapshot?.revision ?? 0);

	function read(next = television(), renew = false) {
		const changed = snapshot?.revision !== next.revision;
		snapshot = next;
		if (selection && selection === next.current && !next.loading && (renew || changed)) {
			const list = television({ action: 'list', id: selection, revision: next.revision });
			channels = list.channels ?? [];
			const enabled = sections(channels);
			if (!enabled.includes(section)) {
				section = enabled[0] ?? 'live';
				station = undefined;
			}
			if (station) schedule = television({ action: 'schedule', id: selection, revision: next.revision, index: station.index }).schedule ?? [];
		}
	}

	function select(id: string, explicit = false) {
		selection = id;
		section = 'live';
		amount = 60;
		station = undefined;
		channels = [];
		issue = '';
		if (!id || id === 'a1') {
			if (explicit && id && !snapshot?.xplore) {
				void tick().then(() => document.querySelector<HTMLElement>('[data-tv-open]')?.focus());
				void play();
			}
		} else if (snapshot?.current === id && !explicit) read(television(), true);
		else read(television({ action: 'load', id }));
	}

	function play(channel?: Channel, start?: number) {
		if (channel) return startVideo({ action: 'play', id: selection, revision, index: channel.index, start });
		if (selection === 'a1') return startVideo({ action: 'a1' });
	}

	async function startVideo(command: Command) {
		if (!alive || opening || snapshot?.loading || !selection) return;
		const id = selection;
		opening = true;
		issue = '';
		try {
			await request('/api/tv/video', json({}), { failed: (detail: string) => (issue = detail) });
			if (!alive || id !== selection || issue) return;
			queue.clear();
			read(television(command));
		} finally {
			opening = false;
		}
	}

	function star(channel: Channel) {
		read(television({ action: 'star', id: selection, revision, index: channel.index }), true);
		if (section === 'favorites' || !document.activeElement?.closest('.television')) void tick().then(() => focusContent());
	}

	function inspect(channel: Channel) {
		const result = television({ action: 'schedule', id: selection, revision, index: channel.index });
		if (!result.schedule) return read(result);
		station = channel;
		now = Date.now() / 1000;
		schedule = result.schedule;
		void tick().then(() => (document.querySelector<HTMLElement>('.television .ledger button') ??
			document.querySelector<HTMLElement>('.television .line button'))?.focus());
	}

	function closeGuide() {
		const index = station?.index;
		station = undefined;
		void tick().then(() => document.querySelector<HTMLElement>(`[data-channel="${index}"]`)?.focus());
	}

	function refresh() {
		if (!alive) return;
		const result = surface.isTv && available() ? television() : null;
		if (!result?.sources.length) {
			snapshot = undefined;
			void goto('/', { replace: true });
			return;
		}
		read(result, true);
		if (!result.sources.some((s) => s.id === selection)) select(result.defaultId);
	}

	onMount(() => {
		alive = true;
		refresh();
		window.addEventListener('focus', refresh);
		document.addEventListener('visibilitychange', refresh);
		const timer = setInterval(() => {
			if (snapshot?.loading) {
				const result = television();
				read(result);
				if (!result.loading && selection && result.current !== selection && !result.error && selection !== 'a1') select(selection);
				if (!result.loading && document.activeElement === document.body) void tick().then(() => focusContent());
			}
		}, 450);
		const guideTimer = setInterval(() => {
			now = Date.now() / 1000;
			if (selection && selection !== 'a1' && !document.hidden) refresh();
		}, 60000);
		return () => {
			alive = false;
			clearInterval(timer);
			clearInterval(guideTimer);
			document.removeEventListener('visibilitychange', refresh);
			window.removeEventListener('focus', refresh);
		};
	});

	$effect(() => onBack(() => {
		if (!station) return false;
		closeGuide();
		return true;
	}, () => !!station));
</script>

<section class="television">
	{#if snapshot && sources.length}
		<header>
			{#if sources.length > 1 && !snapshot.loading}
				<Choose
					said={t('television.sources')}
					chosen={[selection]}
					options={sources.map((s) => ({ key: s.id, label: s.name }))}
					onpick={(id) => select(id, true)}
				/>
			{:else}
				<h1>{source?.name}</h1>
			{/if}
			{#if selection !== 'a1'}
				<Press tone="bare" disabled={snapshot.loading} onclick={() => select(selection, true)}>{t('television.refresh')}</Press>
			{/if}
		</header>

		{#if issue}
			<p role="alert">{issue}</p>
		{:else if snapshot.error && (selection !== 'a1' || snapshot.xplore || snapshot.error === 'failed')}
			<p role="alert">{t(snapshot.error === 'guide' ? 'television.guideError' : `television.${snapshot.error}`)}</p>
		{/if}

		{#if snapshot.loading}
			<p role="status">{t('television.loading')}</p>
		{:else if selection === 'a1' && snapshot.xplore}
			<Xplore stars={snapshot.a1Stars ?? []} {opening} launch={startVideo}
				toggle={(asset) => read(television({ action: 'a1Star', type: 'CHANNEL', asset }))} />
		{:else if selection === 'a1'}
			<Press data-tv-open tone="go" onclick={() => play()}>
				{t(source?.status === 'connected' ? 'television.open' : 'television.login')} · A1 Xplore TV
			</Press>
		{:else if station}
			<div class="line">
				<Press data-channel={String(station.index)} onclick={closeGuide}>{t('common.back')}</Press>
				<h2>{station.name}</h2>
			</div>
			<Ledger
				items={shows}
				key={(show) => show.start}
				faded={(show) => show.start > now}
				onpick={(show) => {
					if (show.start <= now && station) void play(station, section === 'replay' ? show.start : undefined);
				}}
			>
				{#snippet line(show)}
					<span class="lead">{formatTime(new Date(show.start * 1000))}</span>
					<span class="main">{show.name}</span>
				{/snippet}
				{#snippet aside(show)}
					<div class="info details">
						<span>{formatDate(new Date(show.start * 1000).toISOString())} · {formatTime(new Date(show.start * 1000))} – {formatTime(new Date(show.end * 1000))}</span>
						<h2>{show.name}</h2>
					</div>
					<div class="line actions">
						{#if show.start <= now && now < show.end}
							<Press tone="go" onclick={() => play(station)}>{t('television.live')}</Press>
						{/if}
						{#if show.replay && show.start <= now}
							<Press onclick={() => play(station, show.start)}>
								{t(now < show.end ? 'television.start' : 'television.play')}
							</Press>
						{/if}
					</div>
				{/snippet}
			</Ledger>
		{:else}
			{#if options.length}
				<div class="tabs" data-lands>
					<Choose as="row" chosen={[section]}
						options={options.map((key) => ({ key, label: t(`television.${key}`) }))}
						onpick={(key) => { section = key as Section; amount = 60; }} />
				</div>
			{/if}
			<div class="channels" use:fill>
				{#each visible.slice(0, amount) as channel (channel.index)}
					<div class="line entry">
						<Press
							tone="bare"
							data-channel={String(channel.index)}
							onclick={() => section === 'guide' || section === 'replay' ? inspect(channel) : play(channel)}
						>
							<span class="info"><strong>{channel.name}</strong>
								{#if channel.now}<span>{channel.now}</span>{/if}
							</span>
						</Press>
						{#if section !== 'guide' && section !== 'replay'}
							<Press tone="key" label={t(channel.starred ? 'television.unstar' : 'television.star')} onclick={() => star(channel)}>
								<span class:starred={channel.starred}>{channel.starred ? '★' : '☆'}</span>
							</Press>
						{/if}
					</div>
				{/each}
				{#if visible.length > amount}
					<Press onclick={() => {
						const next = visible[amount]?.index;
						amount += 60;
						void tick().then(() => document.querySelector<HTMLElement>(`[data-channel="${next}"]`)?.focus());
					}}>{t('television.more')}</Press>
				{/if}
			</div>
		{/if}
	{/if}
</section>

<style>
	.television {
		max-width: 62rem;
		padding: 1.6rem 1.8rem 0;
	}
	header, .line { display: flex; align-items: center; gap: 1rem; }
	header { justify-content: space-between; margin-bottom: 1.1rem; }
	h1, h2 { margin: 0; overflow-wrap: anywhere; }
	h1 { font-size: var(--fs-xl); }
	h2 { font-size: var(--fs-l); }
	.actions { flex-wrap: wrap; margin-top: 1rem; }
	.television :global(.ledger) { margin-top: 1.1rem; }
	.tabs { margin-bottom: 1rem; }
	.channels { overflow-y: auto; scrollbar-width: none; padding: 0 .4rem; }
	.entry { padding: .5rem 0; border-bottom: 1px solid var(--border); }
	.entry :global(button[data-channel]) { flex: 1; text-align: left; min-width: 0; }
	.info { min-width: 0; flex: 1; display: flex; flex-direction: column; gap: .15rem; overflow-wrap: anywhere; }
	.info.details { flex: 0 0 auto; }
	.info span { font-size: var(--fs-s); color: var(--muted); }
	.starred { color: var(--accent); }
	[role="alert"] { color: var(--danger); }
</style>
