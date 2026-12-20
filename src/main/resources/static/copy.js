// "Copy" buttons: copy the link in the hidden input just before the button. Where the clipboard is not available
// (plain http on another host, or permission denied), show the link selected instead, so it can still be copied.
function copyLink(button) {
    const input = button.previousElementSibling;
    const copied = navigator.clipboard ? navigator.clipboard.writeText(input.value) : Promise.reject();
    copied.then(() => { button.textContent = 'Copied'; }, () => {
        input.type = 'text';
        input.readOnly = true;
        input.classList.add('copy-link');
        input.select();
        button.textContent = 'Copy it from the box';
    });
}
