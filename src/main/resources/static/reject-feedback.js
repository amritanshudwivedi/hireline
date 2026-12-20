// The Reject form's "Draft with AI": asks for a draft, then checks every 1.5 s until it is written, and fills the
// feedback box in place, so the reason and anything typed stay. Text the recruiter already wrote is never replaced
// without them pressing "Replace my text with it".
document.addEventListener('DOMContentLoaded', () => {
    const box = document.querySelector('[data-testid=reject-feedback]');
    if (!box) return;
    const url = box.dataset.url;
    const text = box.querySelector('textarea[name=feedback]');
    const button = box.querySelector('[data-testid=draft-feedback]');
    const part = name => box.querySelector(`[data-testid=feedback-${name}]`);
    const show = (name, on) => { part(name).hidden = !on; };
    let ready = null;

    function update(view) {
        show('drafting', view.status === 'DRAFTING');
        button.hidden = view.status === 'DRAFTING';
        show('failed', view.status === 'FAILED');
        if (view.status === 'DONE') {
            button.textContent = 'Draft again';
            if (text.value.trim() === '' || text.value === ready) {
                text.value = view.draft;
                ready = view.draft;
                show('drafted', true);
                show('ready', false);
            } else {
                ready = view.draft;
                show('ready', true);
            }
        }
        if (view.status === 'DRAFTING') setTimeout(poll, 1500);
    }

    function poll() {
        fetch(url, { headers: { Accept: 'application/json' } }).then(r => r.json()).then(update);
    }

    button.addEventListener('click', () => {
        ready = text.value.trim() === '' ? null : ready;
        show('drafted', false);
        show('ready', false);
        fetch(url, { method: 'POST', headers: { Accept: 'application/json' } }).then(r => r.json()).then(update);
    });
    box.querySelector('[data-testid=use-draft]').addEventListener('click', () => {
        text.value = ready;
        show('ready', false);
        show('drafted', true);
    });
    if (box.dataset.status === 'DONE') ready = text.value;
    if (box.dataset.status === 'DRAFTING') { show('drafting', true); button.hidden = true; poll(); }
});
