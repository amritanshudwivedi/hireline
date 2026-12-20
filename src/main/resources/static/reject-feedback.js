// The Reject form's "Draft with AI": asks for a draft, then checks every 1.5 s until it is written, and fills the
// feedback box in place, so the reason and anything typed stay. Text the recruiter wrote (anything that is not the
// AI's last draft, as the server sent it) is replaced only when they press "Replace my text with it".
document.addEventListener('DOMContentLoaded', () => {
    const box = document.querySelector('[data-testid=reject-feedback]');
    if (!box) return;
    const url = box.dataset.url;
    const text = box.querySelector('textarea[name=feedback]');
    const button = box.querySelector('[data-testid=draft-feedback]');
    const part = name => box.querySelector(`[data-testid=feedback-${name}]`);
    const show = (name, on) => { part(name).hidden = !on; };
    let aiDraft = box.dataset.draft || null; // the AI's last draft; the box holds it only while unedited
    let next = null;

    function failed() {
        show('drafting', false);
        show('failed', true);
        button.hidden = false;
    }

    function update(view) {
        if (view.status === 'NONE') { failed(); return; }
        show('drafting', view.status === 'DRAFTING');
        button.hidden = view.status === 'DRAFTING';
        show('failed', view.status === 'FAILED');
        if (view.status === 'DONE') {
            button.textContent = 'Redraft with AI';
            const untouched = text.value.trim() === '' || (aiDraft !== null && text.value === aiDraft);
            aiDraft = view.draft;
            if (untouched) {
                text.value = view.draft;
                show('drafted', true);
            } else {
                next = view.draft;
                show('ready', true);
            }
        }
        if (view.status === 'DRAFTING') setTimeout(poll, 1500);
    }

    function call(options) {
        fetch(url, Object.assign({ headers: { Accept: 'application/json' } }, options))
            .then(r => { if (!r.ok) throw new Error(r.status); return r.json(); })
            .then(update)
            .catch(failed);
    }
    const poll = () => call({});

    button.addEventListener('click', () => {
        show('drafted', false);
        show('ready', false);
        show('failed', false);
        call({ method: 'POST' });
    });
    box.querySelector('[data-testid=use-draft]').addEventListener('click', () => {
        text.value = next;
        show('ready', false);
        show('drafted', true);
    });
    if (box.dataset.status === 'DRAFTING') { show('drafting', true); button.hidden = true; poll(); }
});
