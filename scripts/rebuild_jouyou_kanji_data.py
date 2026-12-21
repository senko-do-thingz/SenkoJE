#!/usr/bin/env python3
"""
Tập lệnh tái tạo có thể lặp lại cho tệp src/main/resources/kanji/jouyou_kanji.json
dựa trên các nguồn dữ liệu mở chính thống của EDRDG:
- KANJIDIC2 (CC BY-SA 4.0): bộ thủ Khang Hi chính (main_radical: 1..214).
- KRADFILE / KRADFILE2 (kradfile-u, CC BY-SA 4.0): thành phần cấu tạo (components).
- kangxi_radicals.json nội bộ: tên chuẩn tiếng Anh và Hán-Việt/tiếng Việt của 214 bộ thủ.

Tập lệnh cũng chuyển đổi xác định toàn bộ 2.846 âm On'yomi từ Hiragana sang Katakana
và chuẩn hóa nghĩa tiếng Việt cho các chữ Quốc tự (Kokuji) bị dịch sai.
"""

from __future__ import annotations

import argparse
import gzip
import json
import os
import sys
import tempfile
import urllib.request
import xml.etree.ElementTree as ET
from pathlib import Path
from typing import Dict, List, Tuple

KANJIDIC2_URL = "https://www.edrdg.org/kanjidic/kanjidic2.xml.gz"
KRADFILE_U_URL = "http://ftp.edrdg.org/pub/Nihongo/kradfile-u.gz"

# Bảng chuẩn hóa các ký tự biến thể trong KRADFILE-U về dạng hiển thị chuẩn Unicode
KRAD_GLYPH_NORMALIZATION: Dict[str, str] = {
    "\u2e85": "亻",  # ⺅ -> 亻 (Bộ Nhân đứng #9)
    "\u2eb9": "耂",  # ⺹ -> 耂 (Bộ Lão #125)
    "\u2ebe": "艹",  # ⺾ -> 艹 (Bộ Thảo #140)
    "\u2ecf": "阝",  # ⻏ -> 阝 (Bộ Ấp bên phải #163)
    "\u2ed6": "阝",  # ⻖ -> 阝 (Bộ Phụ bên trái #170)
    "\ufa66": "辶",  # 辶 -> 辶 (Bộ Sước #162)
    "\uff5c": "丨",  # ｜ -> 丨 (Bộ Cổn #2)
    "\u30ce": "丿",  # ノ -> 丿 (Bộ Phiệt #4)
    "\u30e8": "彐",  # ヨ -> 彐 (Bộ Kệ #58)
}

# Ánh xạ tường minh số bộ thủ Khang Hi cho các ký tự KRADFILE-U đặc biệt hoặc dễ nhầm lẫn
KRAD_EXPLICIT_KANGXI_NUMBER: Dict[str, int] = {
    "\u2e85": 9,    # ⺅ -> 人
    "\u2eb9": 125,  # ⺹ -> 老
    "\u2ebe": 140,  # ⺾ -> 艸
    "\u2ecf": 163,  # ⻏ -> 邑 (bên phải)
    "\u2ed6": 170,  # ⻖ -> 阜 (bên trái)
    "\ufa66": 162,  # 辶 -> 辵
    "\uff5c": 2,    # ｜ -> 丨
    "\u30ce": 4,    # ノ -> 丿
    "\u30e8": 58,   # ヨ -> 彐
}

# Tên chuẩn tiếng Anh và tiếng Việt cho các thành phần cấu tạo KRADFILE không phải bộ thủ Khang Hi
NON_KANGXI_COMPONENT_NAMES: Dict[str, Tuple[str, str]] = {
    "マ": ("Katakana Ma", "Ma (Nét Ma)"),
    "世": ("World", "Thế (Thế giới)"),
    "乃": ("From", "Nãi (Bèn, vậy)"),
    "久": ("Long time", "Cửu (Lâu dài)"),
    "九": ("Nine", "Cửu (Số chín)"),
    "也": ("Also", "Dã (Cũng)"),
    "五": ("Five", "Ngũ (Số năm)"),
    "井": ("Well", "Tỉnh (Cái giếng)"),
    "亡": ("Deceased", "Vong (Mất, trốn)"),
    "元": ("Origin", "Nguyên (Nguồn gốc)"),
    "免": ("Excuse", "Miễn (Miễn trừ)"),
    "冊": ("Tome", "Sách (Quyển sách)"),
    "勿": ("Not", "Vật (Chớ, đừng)"),
    "及": ("Reach", "Cập (Kịp, đến)"),
    "品": ("Goods", "Phẩm (Hàng hóa)"),
    "奄": ("Cover", "Yểm (Che phủ)"),
    "尤": ("Especially", "Vưu (Đặc biệt)"),
    "屯": ("Barracks", "Truân (Đồn trú)"),
    "岡": ("Hill", "Cương (Gò đồi)"),
    "巨": ("Gigantic", "Cự (To lớn)"),
    "巴": ("Comma-shape", "Ba (Hình xoắn)"),
    "并": ("Combine", "Tịnh (Gộp lại)"),
    "滴": ("Drip", "Trích (Nhỏ giọt)"),
    "無": ("Nothingness", "Vô (Không có)"),
}

# Hiệu chỉnh nghĩa tiếng Việt cho các chữ Quốc tự (Kokuji) bị dịch nhầm
KOKUJI_MEANINGS_VI_OVERRIDES: Dict[str, List[str]] = {
    "働": ["Làm việc, lao động"],
}

SAMPLE_KANJI_FOR_DIFF = ["鬱", "学", "愛", "働", "海", "道"]


def download_if_missing(url: str, destination: Path) -> Path:
    """Tải tệp nguồn EDRDG nếu chưa tồn tại trong thư mục đệm cục bộ."""
    if destination.exists() and destination.stat().st_size > 0:
        return destination
    destination.parent.mkdir(parents=True, exist_ok=True)
    request = urllib.request.Request(url, headers={"User-Agent": "SenkoJE-DatasetBuilder/1.0"})
    with urllib.request.urlopen(request, timeout=30) as response:
        destination.write_bytes(response.read())
    return destination


def hiragana_to_katakana(text: str) -> str:
    """Chuyển đổi xác định Hiragana (U+3041..U+3096) sang Katakana (U+30A1..U+30F6)."""
    converted: List[str] = []
    for ch in text:
        code = ord(ch)
        if 0x3041 <= code <= 0x3096:
            converted.append(chr(code + 0x60))
        else:
            converted.append(ch)
    return "".join(converted)


def primary_gloss(raw_text: str) -> str:
    """Lấy nghĩa chính đầu tiên trước dấu phẩy để hiển thị gọn gàng, nhất quán."""
    first = raw_text.split(",", 1)[0].strip()
    return first if first else raw_text.strip()


def load_kangxi_radicals(path: Path) -> Tuple[Dict[int, dict], Dict[str, int]]:
    """Đọc bảng 214 bộ thủ Khang Hi và tạo chỉ mục theo số thứ tự cùng ký tự/biến thể."""
    with path.open("r", encoding="utf-8") as handle:
        radicals = json.load(handle)

    by_number: Dict[int, dict] = {}
    by_glyph: Dict[str, int] = {}
    for item in radicals:
        number = int(item["number"])
        by_number[number] = item
        by_glyph[item["symbol"]] = number
        for variant in item.get("variants", []):
            # Tránh ghi đè ánh xạ trùng của ký tự 阝 (được phân tách rõ qua KRAD_EXPLICIT_KANGXI_NUMBER)
            by_glyph.setdefault(variant, number)
    return by_number, by_glyph


def parse_kanjidic2_main_radicals(kanjidic2_gz: Path, target_kanji: set[str]) -> Dict[str, int]:
    """Trích xuất số bộ thủ Khang Hi cổ điển (1..214) từ KANJIDIC2 cho toàn bộ Jouyou Kanji."""
    result: Dict[str, int] = {}
    with gzip.open(kanjidic2_gz, "rb") as stream:
        for _, elem in ET.iterparse(stream, events=("end",)):
            if elem.tag == "character":
                literal = elem.findtext("literal")
                if literal in target_kanji:
                    for rad_value in elem.findall("./radical/rad_value"):
                        if rad_value.get("rad_type") == "classical" and rad_value.text:
                            result[literal] = int(rad_value.text)
                            break
                elem.clear()
    return result


def parse_kradfile_u(kradfile_u_gz: Path) -> Dict[str, List[str]]:
    """Đọc phân rã thành phần cấu tạo chữ Hán từ tệp EDRDG kradfile-u.gz."""
    decomposition: Dict[str, List[str]] = {}
    with gzip.open(kradfile_u_gz, "rt", encoding="utf-8") as handle:
        for line in handle:
            stripped = line.strip()
            if not stripped or stripped.startswith("#") or " : " not in stripped:
                continue
            kanji, raw_components = stripped.split(" : ", 1)
            decomposition[kanji.strip()] = raw_components.strip().split()
    return decomposition


def format_kangxi_names(radical_entry: dict, display_glyph: str) -> Tuple[str, str]:
    """Định dạng tên bộ thủ tiếng Anh và tiếng Việt nhất quán từ kangxi_radicals.json."""
    en_gloss = primary_gloss(radical_entry["meaningEn"])
    vi_sino = radical_entry["sinoVietnamese"].strip()
    vi_gloss = primary_gloss(radical_entry["meaningVi"])
    return f"{en_gloss} ({display_glyph})", f"{vi_sino} ({vi_gloss})"


def build_radical_metadata(
    main_radical_number: int,
    raw_components: List[str],
    kangxi_by_number: Dict[int, dict],
    kangxi_by_glyph: Dict[str, int],
) -> Tuple[List[str], List[str], List[str]]:
    """
    Tạo danh sách components (ký tự chuẩn), radicals (EN) và radicals_vi (VI)
    từ bộ thủ Khang Hi chính kết hợp phân rã KRADFILE-U, loại bỏ trùng lặp.
    """
    normalized_components: List[str] = []
    seen_components: set[str] = set()

    radicals_en: List[str] = []
    radicals_vi: List[str] = []
    seen_en: set[str] = set()
    seen_vi: set[str] = set()
    seen_kangxi_numbers: set[int] = set()

    # Đưa bộ thủ Khang Hi chính lên đầu để người học nhận diện ngay bộ thủ tra cứu chuẩn
    main_entry = kangxi_by_number[main_radical_number]
    main_display_glyph = main_entry["symbol"]
    for raw_comp in raw_components:
        comp_num = KRAD_EXPLICIT_KANGXI_NUMBER.get(raw_comp) or kangxi_by_glyph.get(raw_comp)
        if comp_num == main_radical_number:
            main_display_glyph = KRAD_GLYPH_NORMALIZATION.get(raw_comp, raw_comp)
            break

    main_en, main_vi = format_kangxi_names(main_entry, main_display_glyph)
    radicals_en.append(main_en)
    radicals_vi.append(main_vi)
    seen_en.add(main_en)
    seen_vi.add(main_vi)
    seen_kangxi_numbers.add(main_radical_number)

    for raw_comp in raw_components:
        display_glyph = KRAD_GLYPH_NORMALIZATION.get(raw_comp, raw_comp)
        if display_glyph not in seen_components:
            seen_components.add(display_glyph)
            normalized_components.append(display_glyph)

        comp_num = KRAD_EXPLICIT_KANGXI_NUMBER.get(raw_comp) or kangxi_by_glyph.get(raw_comp)
        if comp_num is not None:
            if comp_num in seen_kangxi_numbers:
                continue
            seen_kangxi_numbers.add(comp_num)
            en_label, vi_label = format_kangxi_names(kangxi_by_number[comp_num], display_glyph)
        elif display_glyph in NON_KANGXI_COMPONENT_NAMES:
            en_base, vi_label = NON_KANGXI_COMPONENT_NAMES[display_glyph]
            en_label = f"{en_base} ({display_glyph})"
        else:
            raise ValueError(f"Unmapped KRADFILE component glyph: {raw_comp!r} (normalized: {display_glyph!r})")

        if en_label not in seen_en:
            seen_en.add(en_label)
            radicals_en.append(en_label)
        if vi_label not in seen_vi:
            seen_vi.add(vi_label)
            radicals_vi.append(vi_label)

    return normalized_components, radicals_en, radicals_vi


def gzip_size(payload: bytes) -> int:
    """Tính kích thước nén gzip mức 9 của chuỗi byte đầu vào."""
    return len(gzip.compress(payload, compresslevel=9))


def main() -> int:
    parser = argparse.ArgumentParser(
        description="Rebuild SenkoJE jouyou_kanji.json from authoritative EDRDG KANJIDIC2 and KRADFILE-U sources."
    )
    parser.add_argument(
        "--repo-root",
        type=Path,
        default=Path(__file__).resolve().parent.parent,
        help="Path to the SenkoJE repository root.",
    )
    parser.add_argument(
        "--cache-dir",
        type=Path,
        default=Path(tempfile.gettempdir()) / "senkoje-edrdg-cache",
        help="Local cache directory for downloaded EDRDG archives.",
    )
    parser.add_argument(
        "--kanjidic2",
        type=Path,
        default=None,
        help="Optional local path to kanjidic2.xml.gz.",
    )
    parser.add_argument(
        "--kradfile-u",
        type=Path,
        default=None,
        help="Optional local path to kradfile-u.gz.",
    )
    parser.add_argument(
        "--dry-run",
        action="store_true",
        help="Run transformation and print diff summary without overwriting jouyou_kanji.json.",
    )
    args = parser.parse_args()

    jouyou_path = args.repo_root / "src" / "main" / "resources" / "kanji" / "jouyou_kanji.json"
    kangxi_path = args.repo_root / "src" / "main" / "resources" / "kanji" / "kangxi_radicals.json"

    kanjidic2_path = args.kanjidic2 or download_if_missing(KANJIDIC2_URL, args.cache_dir / "kanjidic2.xml.gz")
    kradfile_path = args.kradfile_u or download_if_missing(KRADFILE_U_URL, args.cache_dir / "kradfile-u.gz")

    original_bytes = jouyou_path.read_bytes()
    original_data: Dict[str, dict] = json.loads(original_bytes.decode("utf-8"))
    kangxi_by_number, kangxi_by_glyph = load_kangxi_radicals(kangxi_path)

    target_kanji = set(original_data.keys())
    main_radicals = parse_kanjidic2_main_radicals(kanjidic2_path, target_kanji)
    krad_map = parse_kradfile_u(kradfile_path)

    missing_main = sorted(target_kanji - set(main_radicals.keys()))
    missing_krad = sorted(target_kanji - set(krad_map.keys()))
    if missing_main or missing_krad:
        print(f"ERROR: Missing KANJIDIC2 main_radical: {missing_main}", file=sys.stderr)
        print(f"ERROR: Missing KRADFILE-U components: {missing_krad}", file=sys.stderr)
        return 1

    updated_data: Dict[str, dict] = {}
    stats = {
        "total_kanji": len(original_data),
        "main_radical_added": 0,
        "components_added": 0,
        "radicals_changed": 0,
        "radicals_empty_fixed": 0,
        "radicals_vi_changed": 0,
        "onyomi_entries_converted": 0,
        "onyomi_kanji_changed": 0,
        "meanings_vi_changed": 0,
    }

    for kanji, entry in original_data.items():
        main_radical = main_radicals[kanji]
        if not (1 <= main_radical <= 214):
            raise ValueError(f"Invalid main_radical {main_radical} for {kanji}")

        components, radicals_en, radicals_vi = build_radical_metadata(
            main_radical,
            krad_map[kanji],
            kangxi_by_number,
            kangxi_by_glyph,
        )

        old_onyomi = entry.get("onyomi", [])
        new_onyomi = [hiragana_to_katakana(reading) for reading in old_onyomi]
        converted_here = sum(1 for old, new in zip(old_onyomi, new_onyomi) if old != new)
        stats["onyomi_entries_converted"] += converted_here
        if new_onyomi != old_onyomi:
            stats["onyomi_kanji_changed"] += 1

        old_meanings_vi = entry.get("meanings_vi", [])
        new_meanings_vi = KOKUJI_MEANINGS_VI_OVERRIDES.get(kanji, old_meanings_vi)
        if new_meanings_vi != old_meanings_vi:
            stats["meanings_vi_changed"] += 1

        if entry.get("main_radical") != main_radical:
            stats["main_radical_added"] += 1
        if entry.get("components") != components:
            stats["components_added"] += 1
        if not entry.get("radicals"):
            stats["radicals_empty_fixed"] += 1
        if entry.get("radicals") != radicals_en:
            stats["radicals_changed"] += 1
        if entry.get("radicals_vi") != radicals_vi:
            stats["radicals_vi_changed"] += 1

        updated_data[kanji] = {
            "strokes": entry["strokes"],
            "jlpt": entry.get("jlpt"),
            "grade": entry.get("grade"),
            "main_radical": main_radical,
            "components": components,
            "radicals": radicals_en,
            "onyomi": new_onyomi,
            "kunyomi": entry.get("kunyomi", []),
            "meanings": entry.get("meanings", []),
            "han_viet": entry.get("han_viet", []),
            "radicals_vi": radicals_vi,
            "meanings_vi": new_meanings_vi,
        }

    new_bytes = json.dumps(updated_data, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
    if not args.dry_run:
        jouyou_path.write_bytes(new_bytes)

    old_raw = len(original_bytes)
    new_raw = len(new_bytes)
    old_gz = gzip_size(original_bytes)
    new_gz = gzip_size(new_bytes)

    print("=== Jouyou Kanji Rebuild Summary ===")
    for key, value in stats.items():
        print(f"  {key}: {value}")
    print(f"  raw_bytes: {old_raw} -> {new_raw} (delta: {new_raw - old_raw:+d} bytes)")
    print(f"  gzip_bytes: {old_gz} -> {new_gz} (delta: {new_gz - old_gz:+d} bytes)")
    print("\n=== Before / After Samples ===")
    for sample in SAMPLE_KANJI_FOR_DIFF:
        before = original_data[sample]
        after = updated_data[sample]
        print(f"[{sample}]")
        print(f"  BEFORE: radicals={before.get('radicals')} | radicals_vi={before.get('radicals_vi')} | onyomi={before.get('onyomi')} | meanings_vi={before.get('meanings_vi')}")
        print(f"  AFTER : main_radical={after['main_radical']} | components={after['components']} | radicals={after['radicals']} | radicals_vi={after['radicals_vi']} | onyomi={after['onyomi']} | meanings_vi={after['meanings_vi']}")

    return 0


if __name__ == "__main__":
    raise SystemExit(main())
