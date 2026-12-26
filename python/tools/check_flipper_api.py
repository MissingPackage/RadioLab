"""Compares the names of flipper_api.txt with the type definitions of a firmware.

    python tools/check_flipper_api.py <firmware>/applications/system/js_app/packages/fz-sdk

Prints the names that only one of the two has. The descriptions of RadioLab are its own: nothing
is copied from the definitions, which have another licence.
"""

import re
import sys
from pathlib import Path

GUIDE = Path(__file__).resolve().parents[2] / "core/src/main/resources/app/radiolab/core/mjs/flipper_api.txt"
GLOBALS = "(globals)"
TYPES = "(types)"

# Built into the interpreter, or registered in C, without a definition.
UNDOCUMENTED = {"NaN", "isNaN", "gc", "ffi", "ffi_address"}
IGNORED = {"factory", "constructor", "toString", "valueOf", "default", "export", "interface", "function"}


def described() -> dict[str, set[str]]:
    """Names of the guide, for each module; the members of the types are together."""
    out: dict[str, set[str]] = {}
    module = ""
    for line in GUIDE.read_text(encoding="utf-8").splitlines():
        if m := re.match(r"module (\S+)", line):
            module = m[1]
            out[module] = set()
        elif line.startswith("type "):
            module = TYPES
            out.setdefault(module, set())
        elif m := re.match(r"(?:fn|value|prop) (\w+)", line):
            out[module].add(m[1])
    return out


def defined(source: str) -> set[str]:
    """Functions, constants and members of a definition file, without comments and texts."""
    source = re.sub(r"/\*.*?\*/|//[^\n]*", "", source, flags=re.S)
    source = re.sub(r"\"[^\"\n]*\"", '""', source)
    names = set(re.findall(r"^\s*(?:export\s+)?(?:declare\s+)?(?:function|const|let|var)\s+(\w+)", source, flags=re.M))
    # Members of a type begin a line; so would parameters written one per line, which end with a comma or nothing.
    names |= set(re.findall(r"^\s*(?:readonly\s+)?(\w+)\??\s*(?:<[^>]*>)?\([^;]*\)\s*:[^;]*;", source, flags=re.M))
    names |= set(re.findall(r"^\s*(?:readonly\s+)?(\w+)\??\s*:[^,\n]*[;,]?$", source, flags=re.M))
    return names - IGNORED


def main(sdk: Path) -> int:
    guide = described()
    files = {str(f.relative_to(sdk))[: -len(".d.ts")].removesuffix("/index"): f for f in sdk.rglob("*.d.ts") if "node_modules" not in f.parts}
    sources = {name: f.read_text(encoding="utf-8") for name, f in files.items()}
    everywhere = set(re.findall(r"\w+", "\n".join(sources.values())))
    wrong = [f"{m}: the firmware has no such module" for m in guide if m not in sources and m not in (GLOBALS, TYPES)]
    for module, names in guide.items():
        words = set(re.findall(r"\w+", sources[module])) if module in sources else everywhere
        # Every view is made through the same factory, defined with the gui module.
        extra = {"make", "makeWith"} if module.startswith("gui/") else set()
        wrong += [f"{module}: {n} is not in the definitions" for n in sorted(names - words - extra - UNDOCUMENTED)]
    known = set().union(*guide.values())
    missing = [f"{m}: {n} is not in the guide" for m, s in sources.items() for n in sorted(defined(s) - known)]
    missing += [f"{m}: this module is not in the guide" for m in sources if m not in guide and m != "global"]
    print("\n".join(["Only in the guide:", *wrong, "", "Only in the firmware:", *missing]))
    return 1 if wrong else 0


if __name__ == "__main__":
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    sys.exit(main(Path(sys.argv[1])))
