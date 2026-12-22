def split_text(text: str, size: int = 1000, overlap: int = 150) -> list[str]:
    """Deterministic character windows; prefer whitespace boundaries."""
    if size < 2 or not 0 <= overlap < size // 2:
        raise ValueError("Invalid chunk size/overlap")
    text = text.strip()
    chunks = []
    start = 0
    while start < len(text):
        end = min(start + size, len(text))
        if end < len(text):
            boundary = max(text.rfind(" ", start + size // 2, end),
                           text.rfind("\n", start + size // 2, end))
            if boundary > start:
                end = boundary
        chunk = text[start:end].strip()
        if chunk:
            chunks.append(chunk)
        if end == len(text):
            break
        start = end - overlap
        # If the overlap begins in the middle of a word, advance to a boundary
        # only when doing so would not eliminate the overlap.
        if overlap and start > 0 and not text[start - 1].isspace():
            for pos in range(start, end):
                if text[pos].isspace():
                    start = pos + 1
                    break
    return chunks
