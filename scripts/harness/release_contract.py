"""Read the project matrix without rewriting status or promoting a task to VERIFIED."""
from pathlib import Path
import argparse
import re
import sys

STATES = {"TODO", "IN_PROGRESS", "VERIFYING", "VERIFIED", "BLOCKED", "DEFERRED", "NOT_APPLICABLE"}
STAGES = {f"E{i}" for i in range(10)}


def rows(text):
    for line in text.splitlines():
        if line.startswith("|") and line.endswith("|"):
            cells = [cell.strip() for cell in line[1:-1].split("|")]
            if re.fullmatch(r"[GE][0-9]+", cells[0]):
                yield cells


def audit(root, ready=False):
    root = root.resolve()
    scope = list(rows((root / "GOALS.md").read_text(encoding="utf-8")))
    goals = {row[0] for row in scope}
    plan = list(rows((root / "PLANS.md").read_text(encoding="utf-8")))
    errors = []
    if not goals or any(not key.startswith("G") for key in goals) or len(goals) != len(scope):
        errors.append("В GOALS.md нужны уникальные идентификаторы целей.")
    states = {}
    for row in plan:
        key, status = row[0], row[-1]
        if key in states:
            errors.append(f"{key} повторяется в PLANS.md.")
        states[key] = status
        if status not in STATES:
            errors.append(f"{key} имеет неизвестный статус {status}.")
        if key in goals:
            link = re.search(r"\[[^]]+\]\(([^)#]+)(?:#[^)]+)?\)", row[-2]) if len(row) == 5 else None
            path = (root / link[1]).resolve() if link else None
            if not path or root not in path.parents or not path.is_file() or path.stat().st_size == 0:
                errors.append(f"{key} требует ссылки на непустой файл с результатами в проекте.")
        if ready and status != "VERIFIED":
            errors.append(f"{key} ещё требует проверки. Текущий статус {status}.")
    for key in sorted((STAGES | goals) - states.keys()):
        errors.append(f"{key} отсутствует в PLANS.md.")
    for key in sorted(states.keys() - (STAGES | goals)):
        errors.append(f"{key} отсутствует в контракте.")
    return states, errors


def main():
    parser = argparse.ArgumentParser(description="Сверить цели Феории и статусы в плане.")
    parser.add_argument("--ready", action="store_true", help="Потребовать VERIFIED для всех целей и этапов этой беты")
    states, errors = audit(Path(__file__).resolve().parents[2], parser.parse_args().ready)
    for status in sorted(set(states.values())):
        print(status, " ".join(sorted(key for key, value in states.items() if value == status)))
    for error in errors:
        print(error, file=sys.stderr)
    return 1 if errors else 0


if __name__ == "__main__":
    raise SystemExit(main())
