<script lang="ts">
	import { onMount, tick } from 'svelte';
	import { t } from '#lib/i18n/index.js';
	import { Field, Heading } from '#lib/kit/index.js';
	import Press from '#lib/tvui/Press.svelte';
	import { onBack } from '#lib/keep/back.svelte.js';
	import { surface } from '#lib/keep/surface.svelte.js';
	import { available, secureAddress, sorted, television, type Command, type Source, type TvState } from '#lib/tv/television.js';

	let snapshot = $state<TvState>();
	let adding = $state(false);
	let name = $state('');
	let url = $state('');
	let guide = $state('');
	let confirm = $state<Source>();
	let pending = $state(false);
	let sources = $derived(sorted(snapshot?.sources ?? []));
	let valid = $derived(name.trim() && secureAddress(url) && (!guide.trim() || secureAddress(guide)));
	let form = $state<HTMLFormElement>();
	let add = $state<HTMLDivElement>();

	function update(command?: Command) {
		if (!surface.isTv || !available()) return;
		snapshot = television(command);
		if (pending && !snapshot.loading) {
			pending = false;
			if (!snapshot.error || snapshot.error === 'noGuide') close();
		}
	}

	function connectA1() {
		update({ action: 'a1' });
		void tick().then(() => document.querySelector<HTMLElement>('[data-a1-open]')?.focus());
	}

	function focusAdd() {
		void tick().then(() => add?.querySelector('button')?.focus());
	}

	function close() {
		adding = false;
		confirm = undefined;
		name = url = guide = '';
		focusAdd();
	}

	function disconnect(source: Source) {
		update({ action: 'disconnect', id: source.id });
		close();
	}

	function save(event: SubmitEvent) {
		event.preventDefault();
		if (!valid || snapshot?.loading) return;
		pending = true;
		update({ action: 'add', name: name.trim(), url: url.trim(), guide: guide.trim() });
	}

	onMount(() => {
		const refresh = () => update();
		refresh();
		window.addEventListener('focus', refresh);
		document.addEventListener('visibilitychange', refresh);
		const timer = setInterval(() => { if (snapshot?.loading) refresh(); }, 500);
		return () => {
			clearInterval(timer);
			window.removeEventListener('focus', refresh);
			document.removeEventListener('visibilitychange', refresh);
		};
	});

	$effect(() => onBack(() => {
		if (!adding && !confirm) return false;
		if (!snapshot?.loading) close();
		return true;
	}, () => adding || !!confirm));
</script>

<section class="sources">
	<h1>{t('television.title')}</h1>
	<Heading label={t('television.sources')} />
	{#if !surface.isTv || !available()}
		<p>{t('television.unavailable')}</p>
	{:else if snapshot}
		{#if adding}
			<form bind:this={form} onsubmit={save}>
				<Field id="tv-name" label={t('television.name')} bind:value={name} autocomplete="off" />
				<Field id="tv-url" label={t('television.m3u')} type="url" bind:value={url} autocomplete="off" />
				<Field id="tv-guide" label={t('television.xml')} type="url" bind:value={guide} autocomplete="off" />
				<div class="actions">
					<Press tone="go" type="submit" disabled={!valid || snapshot.loading}>{t('television.connect')}</Press>
					<Press onclick={close} disabled={snapshot.loading}>{t('television.cancel')}</Press>
				</div>
			</form>
		{:else if confirm}
			<p>{t('television.remove', { name: confirm.name })}</p>
			<div class="actions">
				<Press onclick={close}>{t('television.cancel')}</Press>
				<Press onclick={() => confirm && disconnect(confirm)}>{t('television.disconnect')}</Press>
			</div>
		{:else}
			{#each sources as source (source.id)}
				<div class="source">
					<div class="identity">
						<strong>{source.name}</strong>
						<span>{source.id === 'a1' && snapshot.xplore ? t('television.operator') : t(`television.${source.status}`)}{source.guide ? ' · XMLTV' : ''}</span>
					</div>
					<div class="actions">
						{#if source.id === snapshot.defaultId}
							<span class="default">{t('television.default')}</span>
						{:else}
							<Press disabled={snapshot.loading} onclick={() => update({ action: 'default', id: source.id })}>{t('television.makeDefault')}</Press>
						{/if}
						{#if source.id === 'a1'}
							<Press data-a1-open disabled={snapshot.loading} onclick={() => update({ action: 'a1' })}>{snapshot.xplore ? 'A1 Web · ' : ''}{t(source.status === 'connected' ? 'television.open' : 'television.login')}</Press>
						{:else}
							<Press disabled={snapshot.loading} onclick={() => update({ action: 'load', id: source.id })}>{t('television.refresh')}</Press>
						{/if}
						<Press disabled={snapshot.loading} onclick={() => { confirm = source; void tick().then(() => document.querySelector<HTMLElement>('.sources .actions button')?.focus()); }}>
							{t('television.disconnect')}
						</Press>
					</div>
				</div>
			{/each}
			<div class="actions add" bind:this={add}>
				{#if !sources.some((source) => source.id === 'a1')}
					<Press tone="go" disabled={snapshot.loading} onclick={connectA1}>A1 Xplore TV</Press>
				{/if}
				<Press disabled={snapshot.loading} onclick={() => { adding = true; void tick().then(() => form?.querySelector('input')?.focus()); }}>
					IPTV · M3U
				</Press>
			</div>
		{/if}
		{#if snapshot.loading}
			<p role="status">{t('television.loading')}</p>
		{:else if snapshot.error}
			<p role="alert">{t(snapshot.error === 'guide' ? 'television.guideError' : `television.${snapshot.error}`)}</p>
		{/if}
	{/if}
</section>

<style>
	.sources {
		max-width: 52rem;
		margin: auto;
		padding: 2rem;
	}
	h1 { margin: 0 0 1.3rem; }
	form { display: grid; gap: 0.9rem; max-width: 36rem; margin-top: 1rem; }
	.source, .actions { display: flex; flex-wrap: wrap; align-items: center; gap: 0.75rem; }
	.source { padding: 1rem 0; border-bottom: 1px solid var(--border); justify-content: space-between; }
	.identity { display: flex; flex-direction: column; gap: 0.2rem; overflow-wrap: anywhere; }
	.identity span { color: var(--muted); font-size: var(--fs-s); }
	.default { color: var(--accent); }
	.add { margin-top: 1.4rem; }
	[role="alert"] { color: var(--danger); }
</style>
