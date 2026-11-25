// Minimal, safe Markdown-ish renderer for AI text responses.
// Escapes HTML first (so the model can't inject markup), then converts a
// small set of common Markdown patterns into real HTML: **bold**,
// *italic*, `code`, and line breaks. This is intentionally limited in
// scope — just enough to make chat/recipe output readable instead of
// showing raw asterisks.

function escapeHtml(str) {
    return str
        .replace(/&/g, '&amp;')
        .replace(/</g, '&lt;')
        .replace(/>/g, '&gt;');
}

export function renderMarkdown(text) {
    if (!text) return '';

    let escaped = escapeHtml(text);

    // Bold: **text** or __text__
    escaped = escaped.replace(/\*\*(.+?)\*\*/g, '<strong>$1</strong>');
    escaped = escaped.replace(/__(.+?)__/g, '<strong>$1</strong>');

    // Italic: *text* or _text_ (after bold has already consumed **)
    escaped = escaped.replace(/\*(.+?)\*/g, '<em>$1</em>');
    escaped = escaped.replace(/(^|\s)_(.+?)_(?=\s|$)/g, '$1<em>$2</em>');

    // Inline code: `code`
    escaped = escaped.replace(/`(.+?)`/g, '<code>$1</code>');

    // Line breaks
    escaped = escaped.replace(/\n/g, '<br/>');

    return escaped;
}
