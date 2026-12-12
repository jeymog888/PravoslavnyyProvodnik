"""Static inventory of the Android UI. No Kotlin parser or build required."""
import argparse
from collections import defaultdict
from pathlib import Path
import re
import sys

ROOT = Path(__file__).resolve().parents[2]
UI = ROOT / "app/src/main/java/ru/liturgyguide/ui"
OUT = ROOT / "docs/design-inventory.tsv"
# A type annotation on a parameter isn't a component declaration.
COMPONENT = re.compile(
    r"(?m)^[ \t]*@Composable\s+(?:(?:@\w+(?:\([^\n]*\))?|private|internal|public|inline)\s+)*"
    r"fun\s+(?:<[^>]*>\s+)?([\w.]+)\s*\("
)
TAG = re.compile(r"\.testTag\s*\(")
CONTROL = re.compile(
    r"\b(Button|TextButton|OutlinedButton|FilledTonalButton|IconButton|FilledTonalIconButton|"
    r"OutlinedIconButton|FloatingActionButton|OutlinedTextField|BasicTextField|TextField|Switch|"
    r"RadioButton|Slider|Checkbox|FilterChip|AssistChip|InputChip|DropdownMenu|DropdownMenuItem|"
    r"ModalBottomSheet|GuideModalSheet|Dialog|AlertDialog|DatePickerDialog|DatePicker|"
    r"SnackbarHost|showSnackbar|BackHandler|clickable|toggleable|combinedClickable|selectable|"
    r"pointerInput|onClick|onLongClick|rememberLauncherForActivityResult)\s*(?=[({])"
)


def tag_value(text, start):
    """Preserve parameters, interpolation and nested calls, rather than inventing concrete IDs."""
    quoted = escaped = False
    depth = 1
    for end in range(start, len(text)):
        c = text[end]
        if escaped:
            escaped = False
        elif quoted and c == "\\":
            escaped = True
        elif c == '"':
            quoted = not quoted
        elif not quoted:
            depth += (c == "(") - (c == ")")
            if depth == 0:
                return " ".join(text[start:end].split())
    raise ValueError(f"Unclosed testTag at character {start}")


def render():
    # Keep one entry per file, type and expression with a list of occurrence lines.
    rows = ["file\tkind\tsymbol_or_expression\tlines"]
    for path in sorted(UI.rglob("*.kt")):
        text = path.read_text(encoding="utf-8")
        groups = defaultdict(list)
        for kind, pattern in (("compose", COMPONENT), ("tag", TAG), ("control", CONTROL)):
            for match in pattern.finditer(text):
                prefix = text[text.rfind("\n", 0, match.start()) + 1:match.start()].strip()
                if prefix.startswith(("//", "*", "/*")) or (kind == "control" and prefix.endswith("fun")):
                    continue
                name = tag_value(text, match.end()) if kind == "tag" else match[1]
                groups[kind, name].append(text.count("\n", 0, match.start()) + 1)
        for (kind, name), lines in groups.items():
            rows.append(f"{path.relative_to(UI)}\t{kind}\t{name}\t{','.join(map(str, lines))}")
    return "\n".join(rows) + "\n"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true", help="Fail when the tracked index is stale")
    args = parser.parse_args()
    content = render()
    if args.check:
        if not OUT.exists() or OUT.read_bytes() != content.encode("utf-8"):
            sys.exit("Stale UI inventory. Run python3 -B scripts/harness/design_inventory.py")
    else:
        OUT.write_bytes(content.encode("utf-8"))


if __name__ == "__main__":
    main()
