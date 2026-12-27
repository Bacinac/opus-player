function move(code) {
    const current = document.activeElement;
    if (current?.matches('input,textarea,[contenteditable=true]')) return;
    const rect = current?.getBoundingClientRect();
    const origin = current && current !== document.body && rect.width && rect.height;
    const vertical = code === 19 || code === 20;
    const sign = code === 19 || code === 21 ? -1 : 1;
    let best = Infinity;
    let next;
    for (const el of document.querySelectorAll('a[href],button,[tabindex],[role=button],[role=link]')) {
        if (el === current || el.closest('[hidden],[inert],[aria-hidden=true]') ||
            el.matches(':disabled,[aria-disabled=true]') || getComputedStyle(el).visibility !== 'visible') continue;
        const r = el.getBoundingClientRect();
        if (!r.width || !r.height) continue;
        const x = r.left + r.width / 2;
        const y = r.top + r.height / 2;
        let score;
        if (origin) {
            const dx = x - rect.left - rect.width / 2;
            const dy = y - rect.top - rect.height / 2;
            const ahead = sign * (vertical ? dy : dx);
            if (ahead < 1) continue;
            score = ahead + 3 * Math.abs(vertical ? dx : dy);
        } else {
            if (x < 0 || y < 0 || x >= innerWidth || y >= innerHeight) continue;
            score = 2 * y + x;
        }
        if (score < best) {
            best = score;
            next = el;
        }
    }
    if (!next) return;
    if (next.tabIndex < 0 && !next.hasAttribute('tabindex')) next.tabIndex = -1;
    next.focus({ preventScroll: true });
    next.scrollIntoView({ block: 'nearest', inline: 'nearest' });
    if (!document.getElementById('opus-focus')) {
        const style = document.createElement('style');
        style.id = 'opus-focus';
        style.textContent = ':focus { outline: 4px solid white !important; outline-offset: -4px !important; }';
        document.head.appendChild(style);
    }
}
