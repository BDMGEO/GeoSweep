"""Check Python discovery, NumPy API documentation, and strict project typing."""

from __future__ import annotations

import ast
from collections.abc import Iterator
from pathlib import Path
import re
import shutil
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[2]
_SECTION = re.compile(r"^([A-Z][A-Za-z ]*)\n-+$", re.MULTILINE)
_PLACEHOLDER = re.compile(
    r"^(?:Process data|The result|Rendered or calculated result|"
    r"Result produced by the operation.*|Value (?:used|consumed) by this .*)\.$",
    re.IGNORECASE,
)


def _sections(doc: str) -> dict[str, set[str]]:
    """Index unindented fields under NumPy section headers."""
    result: dict[str, set[str]] = {}
    pieces = _SECTION.split(doc)
    for name, body in zip(pieces[1::2], pieces[2::2], strict=True):
        fields = result.setdefault(name, set())
        for line in body.splitlines():
            if line and not line[0].isspace():
                fields.update(key.strip().lstrip("*") for key in line.split(":")[0].split(","))
    return result


def _body_nodes(node: ast.AST) -> Iterator[ast.AST]:
    """Visit one callable's statements without entering nested definitions."""
    for child in ast.iter_child_nodes(node):
        if isinstance(child, (ast.ClassDef, ast.FunctionDef, ast.AsyncFunctionDef, ast.Lambda)):
            continue
        yield child
        yield from _body_nodes(child)


def _function_issues(node: ast.FunctionDef | ast.AsyncFunctionDef) -> Iterator[str]:
    """Compare a callable's documented parameters, outputs, and exceptions to its body."""
    doc = ast.get_docstring(node) or ""
    sections = _sections(doc)
    args = node.args
    parameters = {
        arg.arg
        for arg in (*args.posonlyargs, *args.args, *args.kwonlyargs, args.vararg, args.kwarg)
        if arg and arg.arg not in {"self", "cls"}
    }
    documented = sections.get("Parameters", set())
    for key in sorted(parameters - documented):
        yield f"missing parameter {key}"
    for key in sorted(documented - parameters):
        yield f"obsolete parameter {key}"
    if any(_PLACEHOLDER.fullmatch(line.strip()) for line in doc.splitlines()):
        yield "replace placeholder documentation"

    nodes = list(_body_nodes(node))
    if any(isinstance(item, (ast.Yield, ast.YieldFrom)) for item in nodes):
        if not sections.get("Yields"):
            yield "missing Yields section"
    elif (
        node.returns
        and ast.unparse(node.returns) not in {"None", "Never", "NoReturn"}
        and not sections.get("Returns")
    ):
        yield "missing Returns section"
    for item in nodes:
        if isinstance(item, ast.Raise) and item.exc:
            expr = item.exc.func if isinstance(item.exc, ast.Call) else item.exc
            if isinstance(expr, (ast.Name, ast.Attribute)):
                name = ast.unparse(expr)
                if name not in sections.get("Raises", set()):
                    yield f"missing raised exception {name}"


def check_source(source: str) -> list[str]:
    """Check the public API documentation of a single Python module.

    Parameters
    ----------
    source : str
        Python source text, parsed without importing or executing the module.

    Returns
    -------
    list[str]
        Line numbers, definition names, and documentation mismatches.

    Raises
    ------
    SyntaxError
        The supplied source is not valid Python.
    """
    tree = ast.parse(source)
    issues: list[str] = []
    for node in tree.body:
        if isinstance(node, (ast.FunctionDef, ast.AsyncFunctionDef)) and not node.name.startswith(
            "_"
        ):
            issues.extend(
                f"{node.lineno}: {node.name}: {issue}" for issue in _function_issues(node)
            )
        if not isinstance(node, ast.ClassDef) or node.name.startswith("_"):
            continue
        attrs = _sections(ast.get_docstring(node) or "").get("Attributes", set())
        for method in node.body:
            if not isinstance(method, (ast.FunctionDef, ast.AsyncFunctionDef)):
                continue
            if method.name.startswith("_") and method.name != "__init__":
                continue
            for issue in _function_issues(method):
                issues.append(f"{method.lineno}: {node.name}.{method.name}: {issue}")
            if method.name == "__init__":
                for item in _body_nodes(method):
                    if (
                        isinstance(item, ast.Attribute)
                        and isinstance(item.ctx, ast.Store)
                        and isinstance(item.value, ast.Name)
                        and item.value.id == "self"
                        and not item.attr.startswith("_")
                        and item.attr not in attrs
                    ):
                        issues.append(f"{item.lineno}: {node.name}: missing attribute {item.attr}")
    return issues


def main() -> int:
    """Compare tracked files with Ruff discovery and type-check all discovered sources.

    Returns
    -------
    int
        Nonzero for missing tools, coverage gaps, documentation issues, or mypy failures.
    """
    git = shutil.which("git")
    if not git:
        print("Git is required to check Python file coverage.", file=sys.stderr)
        return 1
    tracked = subprocess.check_output(
        [git, "ls-files", "-z", "--", "*.py", "*.pyi"], cwd=ROOT
    ).decode("utf-8", errors="surrogateescape")
    expected = {Path(name) for name in tracked.split("\0") if name}
    listed = subprocess.check_output(
        [sys.executable, "-m", "ruff", "check", "--show-files", "."], cwd=ROOT, encoding="utf-8"
    )
    sources = {Path(line).relative_to(ROOT) for line in listed.splitlines()}
    errors = [f"{path}: missing from Ruff discovery" for path in sorted(expected - sources)]
    for path in sorted(sources):
        errors.extend(f"{path}:{issue}" for issue in check_source((ROOT / path).read_text("utf-8")))
    for error in errors:
        print(error, file=sys.stderr)
    if not sources:
        print("Ruff discovered no Python sources.", file=sys.stderr)
        return 1
    # Explicit paths include hidden hook and skill directories that mypy skips recursively.
    status = subprocess.run(
        [sys.executable, "-m", "mypy", "--strict", *map(str, sorted(sources))], cwd=ROOT
    ).returncode
    return status or int(bool(errors))


if __name__ == "__main__":
    raise SystemExit(main())
