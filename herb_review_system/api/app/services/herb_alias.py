from __future__ import annotations

import json
import re
from typing import Any


def parse_alias_map(raw: str | None) -> dict[str, str]:
    """Parse BAIDU_HERB_ALIAS_JSON: object mapping API label -> canonical herb name."""
    s = (raw or "").strip()
    if not s:
        return {}
    try:
        data: Any = json.loads(s)
    except json.JSONDecodeError:
        return {}
    if not isinstance(data, dict):
        return {}
    out: dict[str, str] = {}
    for k, v in data.items():
        ks = str(k).strip()
        vs = str(v).strip()
        if ks and vs:
            out[ks] = vs
    return out


def normalize_herb_name_key(name: str | None) -> str:
    """用于比较是否同一味药：去空白、去中英文括号（川牛膝酒 与 川牛膝(酒) 等价）。"""
    if not name:
        return ""
    s = str(name).strip()
    s = s.replace("（", "(").replace("）", ")")
    return re.sub(r"[\s()（）]", "", s)


def herb_names_equivalent(a: str | None, b: str | None) -> bool:
    if not a or not b:
        return False
    return normalize_herb_name_key(a) == normalize_herb_name_key(b)


def map_herb_name(name: str | None, aliases: dict[str, str]) -> str | None:
    if not name:
        return None
    n = name.strip()
    if not n:
        return None
    if n in aliases:
        return aliases[n]
    lower = n.lower()
    for k, v in aliases.items():
        if k.lower() == lower:
            return v
    return n
