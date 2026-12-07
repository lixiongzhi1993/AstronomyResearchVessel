"""一次性：把 LayeringRules 里已清零的 `frozenSdk` 表删掉（R17 收口）。"""

from pathlib import Path

path = Path("app/src/test/java/com/spacetraveler/architecture/LayeringRules.kt")
text = path.read_text(encoding="utf-8")
marker = "    /**\n     * `universe` 的 SDK 债务"
start = text.index(marker)
end = text.rindex("}\n")
text = text[:start].rstrip() + "\n}\n"
path.write_text(text, encoding="utf-8", newline="\n")
print(text[-500:])
