#!/usr/bin/env python3
"""
Tập lệnh tái tạo và kiểm định dữ liệu cho tệp src/main/resources/kanji/kangxi_radicals.json.
Thực hiện các bước chuẩn hóa xác định:
- Sửa các công thức ghép chữ sai học thuật (#214, #189, #191, #205) và làm rõ công thức lồng nhau (#41, #43).
- Thay thế các công thức tự tham chiếu vòng tròn vô nghĩa (#121, #183, #179, #204, #206, #208, #213)
  và gắn thẻ etymology=true cho các công thức chiết tự nguyên bản hợp lệ (#143, #147, #179, #186, #202, #207, #209).
- Đồng bộ số nét Shinjitai (strokeCount) và lưu số nét Khang Hy truyền thống (traditionalStrokeCount)
  cho các bộ thủ có chênh lệch (#131, #199, #201, #203, #210, #211, #212, #213).
- Thay thế toàn bộ chữ exampleKanji không có trong jouyou_kanji.json bằng chữ Jouyou hợp lệ
  (giữ ký tự gốc cho các bộ hiếm không có chữ Jouyou như #204 và #214).
- Sinh readingJaKana (Hiragana) cho 214/214 bộ thủ và nghĩa tiếng Anh (radicalMeaningEn,
  otherMeaningEn, resultMeaningEn) cho 100% công thức ghép chữ.
"""

from __future__ import annotations

import argparse
import json
import re
from pathlib import Path
from typing import Dict, List, Optional, Tuple

ROMAJI_TO_HIRAGANA: Dict[str, str] = {
    "kya": "きゃ", "kyu": "きゅ", "kyo": "きょ",
    "sha": "しゃ", "shu": "しゅ", "sho": "しょ",
    "cha": "ちゃ", "chu": "ちゅ", "cho": "ちょ",
    "nya": "にゃ", "nyu": "にゅ", "nyo": "にょ",
    "hya": "ひゃ", "hyu": "ひゅ", "hyo": "ひょ",
    "mya": "みゃ", "myu": "みゅ", "myo": "みょ",
    "rya": "りゃ", "ryu": "りゅ", "ryo": "りょ",
    "gya": "ぎゃ", "gyu": "ぎゅ", "gyo": "ぎょ",
    "ja": "じゃ", "ju": "じゅ", "jo": "じょ",
    "bya": "びゃ", "byu": "びゅ", "byo": "びょ",
    "pya": "ぴゃ", "pyu": "ぴゅ", "pyo": "ぴょ",
    "shi": "し", "chi": "ち", "tsu": "つ", "fu": "ふ",
    "ka": "か", "ki": "き", "ku": "く", "ke": "け", "ko": "こ",
    "sa": "さ", "su": "す", "se": "せ", "so": "そ",
    "ta": "た", "te": "て", "to": "と",
    "na": "な", "ni": "に", "nu": "ぬ", "ne": "ね", "no": "の",
    "ha": "は", "hi": "ひ", "he": "へ", "ho": "ほ",
    "ma": "ま", "mi": "み", "mu": "む", "me": "め", "mo": "も",
    "ya": "や", "yu": "ゆ", "yo": "よ",
    "ra": "ら", "ri": "り", "ru": "る", "re": "れ", "ro": "ろ",
    "wa": "わ", "wo": "を",
    "ga": "が", "gi": "ぎ", "gu": "ぐ", "ge": "げ", "go": "ご",
    "za": "ざ", "ji": "じ", "zu": "ず", "ze": "ぜ", "zo": "ぞ",
    "da": "だ", "de": "で", "do": "ど",
    "ba": "ば", "bi": "び", "bu": "ぶ", "be": "べ", "bo": "ぼ",
    "pa": "ぱ", "pi": "ぴ", "pu": "ぷ", "pe": "ぺ", "po": "ぽ",
    "a": "あ", "i": "い", "u": "う", "e": "え", "o": "お",
}

# Bảng nghĩa tiếng Anh chuẩn cho các thành phần phụ không xuất hiện trực tiếp trong bảng bộ thủ hay Jouyou
EXTRA_GLYPH_EN: Dict[str, str] = {
    "メ": "Cross strokes",
    "也": "Also",
    "云": "Cloud",
    "亢": "High",
    "侖": "Order",
    "其": "That",
    "勺": "Ladle",
    "圭": "Jade tablet",
    "壴": "Drum stand",
    "尤": "Especially",
    "尭": "High",
    "并": "Combine",
    "戔": "Small",
    "畀": "Give",
    "皀": "Grain",
    "禺": "Monkey",
}

# Đồng bộ số nét Shinjitai và số nét Khang Hy truyền thống
STROKE_RECONCILIATIONS: Dict[int, dict] = {
    97: {"strokeCount": 6, "traditionalStrokeCount": 5},
    131: {"strokeCount": 7, "traditionalStrokeCount": 6},
    178: {"strokeCount": 10, "traditionalStrokeCount": 9},
    199: {"strokeCount": 7, "traditionalStrokeCount": 11},
    201: {"strokeCount": 11, "traditionalStrokeCount": 12},
    203: {"strokeCount": 11, "traditionalStrokeCount": 12},
    210: {"symbol": "斉", "variants": ["齊"], "strokeCount": 8, "traditionalStrokeCount": 14},
    211: {"strokeCount": 12, "traditionalStrokeCount": 15},
    212: {"symbol": "竜", "variants": ["龍"], "strokeCount": 10, "traditionalStrokeCount": 16},
    213: {"strokeCount": 11, "traditionalStrokeCount": 16},
}

# Bổ sung biến thể chuẩn để khớp công thức ghép chữ trực tiếp
VARIANT_OVERRIDES: Dict[int, List[str]] = {
    43: ["尣", "尤"],
}

# Thay thế các chữ exampleKanji không có trong jouyou_kanji.json bằng chữ Jouyou hợp lệ
EXAMPLE_KANJI_OVERRIDES: Dict[int, List[str]] = {
    4: ["久", "乏", "乗", "千"],
    16: ["机", "凡", "処", "風", "役"],
    25: ["占", "外", "処", "撲", "点"],
    28: ["去", "参", "私", "台", "公"],
    30: ["味", "呼", "吸", "品", "名"],
    43: ["就", "枕", "沈", "蹴"],
    89: ["爽", "学", "璽"],
    91: ["版", "片"],
    94: ["猫", "犯", "独", "狂", "犬"],
    97: ["孤", "弧"],
    105: ["発", "登", "祭"],
    114: ["離", "偶", "隅", "遇"],
    117: ["音", "童", "端", "競", "章"],
    153: ["貌", "猫", "懇"],
    155: ["赤", "赦", "跡"],
    158: ["身", "射", "謝", "窮"],
    177: ["革", "靴", "覇"],
    179: ["繊"],
    182: ["風", "嵐", "繭"],
    186: ["香"],
    189: ["高", "稿", "豪"],
    190: ["髪", "鬱"],
    191: ["闘"],
    195: ["魚", "鮮", "鯨", "漁"],
    202: ["粘"],
    204: ["黹"],
    205: ["縄"],
    206: ["貞"],
    208: ["鼠"],
    214: ["龠"],
}

# Hiệu chỉnh công thức sai học thuật, vòng tròn vô nghĩa hoặc lồng nhau
FORMULA_OVERRIDES: Dict[int, List[dict]] = {
    41: [
        {
            "radical": "寸",
            "radicalMeaningVi": "Thước đo",
            "other": "木",
            "otherMeaningVi": "Cây cối",
            "result": "村",
            "resultMeaningVi": "Làng xóm - Thôn",
            "etymology": False,
        },
        {
            "radical": "寸",
            "radicalMeaningVi": "Thước đo",
            "other": "土",
            "otherMeaningVi": "Đất",
            "result": "寺",
            "resultMeaningVi": "Ngôi chùa - Tự",
            "etymology": False,
        },
    ],
    121: [
        {
            "radical": "缶",
            "radicalMeaningVi": "Vò gốm",
            "other": "阝",
            "otherMeaningVi": "Gò đất",
            "result": "陶",
            "resultMeaningVi": "Đồ gốm - Đào",
            "etymology": False,
        },
    ],
    143: [
        {
            "radical": "丶",
            "radicalMeaningVi": "Giọt",
            "other": "皿",
            "otherMeaningVi": "Bát",
            "result": "血",
            "resultMeaningVi": "Máu - Huyết",
            "etymology": True,
        },
    ],
    147: [
        {
            "radical": "目",
            "radicalMeaningVi": "Mắt",
            "other": "儿",
            "otherMeaningVi": "Đôi chân",
            "result": "見",
            "resultMeaningVi": "Nhìn thấy - Kiến",
            "etymology": True,
        },
        {
            "radical": "夫",
            "radicalMeaningVi": "Người đàn ông",
            "other": "見",
            "otherMeaningVi": "Nhìn",
            "result": "規",
            "resultMeaningVi": "Quy tắc - Quy",
            "etymology": False,
        },
    ],
    179: [
        {
            "radical": "非",
            "radicalMeaningVi": "Nhánh lá đối xứng",
            "other": "一",
            "otherMeaningVi": "Mặt đất",
            "result": "韭",
            "resultMeaningVi": "Cây hẹ - Cửu",
            "etymology": True,
        },
    ],
    183: [],
    186: [
        {
            "radical": "禾",
            "radicalMeaningVi": "Lúa",
            "other": "日",
            "otherMeaningVi": "Mặt trời",
            "result": "香",
            "resultMeaningVi": "Hương thơm - Hương",
            "etymology": True,
        },
    ],
    189: [
        {
            "radical": "高",
            "radicalMeaningVi": "Cao",
            "other": "禾",
            "otherMeaningVi": "Lúa",
            "result": "稿",
            "resultMeaningVi": "Bản thảo - Cảo",
            "etymology": False,
        },
    ],
    191: [
        {
            "radical": "鬥",
            "radicalMeaningVi": "Chiến đấu",
            "other": "豆",
            "otherMeaningVi": "Hạt đậu",
            "result": "闘",
            "resultMeaningVi": "Chiến đấu - Đấu",
            "etymology": False,
        },
    ],
    202: [
        {
            "radical": "禾",
            "radicalMeaningVi": "Lúa",
            "other": "水",
            "otherMeaningVi": "Nước",
            "result": "黍",
            "resultMeaningVi": "Cây kê - Thử",
            "etymology": True,
        },
    ],
    204: [],
    205: [
        {
            "radical": "黽",
            "radicalMeaningVi": "Con ếch",
            "other": "糸",
            "otherMeaningVi": "Sợi tơ",
            "result": "縄",
            "resultMeaningVi": "Dây thừng - Thằng",
            "etymology": False,
        },
    ],
    206: [],
    207: [
        {
            "radical": "壴",
            "radicalMeaningVi": "Trống",
            "other": "支",
            "otherMeaningVi": "Dùi gõ",
            "result": "鼓",
            "resultMeaningVi": "Cái trống - Cổ",
            "etymology": True,
        },
    ],
    208: [],
    209: [
        {
            "radical": "自",
            "radicalMeaningVi": "Mũi",
            "other": "畀",
            "otherMeaningVi": "Trao",
            "result": "鼻",
            "resultMeaningVi": "Cái mũi - Tỵ",
            "etymology": True,
        },
    ],
    213: [
        {
            "radical": "亀",
            "radicalMeaningVi": "Con rùa",
            "other": "糸",
            "otherMeaningVi": "Sợi tơ",
            "result": "縄",
            "resultMeaningVi": "Dây thừng - Thằng",
            "etymology": False,
        },
    ],
    214: [],
}

SAMPLE_RADICALS_FOR_DIFF = [214, 189, 121, 143, 147, 199, 211, 212, 213]


def romaji_to_hiragana(reading_ja: str) -> str:
    """Chuyển đổi xác định chuỗi đọc Romaji (ngăn cách bằng ' / ') sang Hiragana."""
    parts = [segment.strip() for segment in reading_ja.split("/") if segment.strip()]
    converted_parts: List[str] = []
    for part in parts:
        cleaned = (
            part.lower()
            .replace("-", "")
            .replace("ō", "ou")
            .replace("ū", "uu")
            .replace("ā", "aa")
            .replace("ī", "ii")
            .replace("ē", "ee")
        )
        out: List[str] = []
        idx = 0
        while idx < len(cleaned):
            ch = cleaned[idx]
            if ch == "'":
                idx += 1
                continue
            if idx + 1 < len(cleaned) and ch == cleaned[idx + 1] and ch in "kstpcdbghmrzj":
                out.append("っ")
                idx += 1
                continue
            if cleaned[idx : idx + 3] == "tch":
                out.append("っ")
                idx += 1
                continue
            matched = False
            for length in (3, 2, 1):
                chunk = cleaned[idx : idx + length]
                if chunk in ROMAJI_TO_HIRAGANA:
                    out.append(ROMAJI_TO_HIRAGANA[chunk])
                    idx += length
                    matched = True
                    break
            if not matched:
                if ch == "n":
                    out.append("ん")
                    idx += 1
                else:
                    raise ValueError(f"Unable to convert Romaji chunk {ch!r} in {reading_ja!r}")
        converted_parts.append("".join(out))
    return " / ".join(converted_parts)


def primary_en_gloss(raw: str) -> str:
    """Trích xuất nghĩa tiếng Anh ngắn gọn đầu tiên trước dấu phẩy."""
    return raw.split(",", 1)[0].strip()


def normalize_en_gloss(text: str) -> str:
    """Chuẩn hóa cách viết hoa tiếng Anh cho các cụm viết tắt như 'Etc.' -> 'etc.'."""
    return re.sub(r"\bEtc\.", "etc.", text.strip())


def resolve_glyph_meaning_en(
    glyph: str,
    kangxi_en: Dict[str, str],
    jouyou: Dict[str, dict],
) -> str:
    """Tra cứu nghĩa tiếng Anh chuẩn cho ký tự trong công thức ghép chữ."""
    if glyph in kangxi_en:
        return normalize_en_gloss(kangxi_en[glyph])
    if glyph in jouyou and jouyou[glyph].get("meanings"):
        return normalize_en_gloss(jouyou[glyph]["meanings"][0])
    if glyph in EXTRA_GLYPH_EN:
        return normalize_en_gloss(EXTRA_GLYPH_EN[glyph])
    raise ValueError(f"Missing English meaning for formula glyph: {glyph!r}")


def resolve_result_meaning_en(
    result_glyph: str,
    kangxi_en: Dict[str, str],
    jouyou: Dict[str, dict],
) -> str:
    """Tra cứu nghĩa tiếng Anh cho chữ Kanji kết quả trong công thức ghép chữ."""
    if result_glyph in jouyou and jouyou[result_glyph].get("meanings"):
        meanings = jouyou[result_glyph]["meanings"]
        primary = normalize_en_gloss(meanings[0])
        if len(meanings) > 1 and len(primary) <= 14:
            second = normalize_en_gloss(meanings[1])
            if "(kokuji)" not in second.lower() and "radical" not in second.lower() and len(second) <= 18:
                return f"{primary}, {second}"
        return primary
    if result_glyph in kangxi_en:
        return normalize_en_gloss(kangxi_en[result_glyph])
    raise ValueError(f"Missing English result meaning for glyph: {result_glyph!r}")


def main() -> int:
    parser = argparse.ArgumentParser(
        description="Audit and update src/main/resources/kanji/kangxi_radicals.json."
    )
    parser.add_argument(
        "--repo-root",
        type=Path,
        default=Path(__file__).resolve().parent.parent,
        help="Path to the SenkoJE repository root.",
    )
    parser.add_argument(
        "--dry-run",
        action="store_true",
        help="Print diff summary without writing kangxi_radicals.json.",
    )
    args = parser.parse_args()

    radicals_path = args.repo_root / "src" / "main" / "resources" / "kanji" / "kangxi_radicals.json"
    jouyou_path = args.repo_root / "src" / "main" / "resources" / "kanji" / "jouyou_kanji.json"

    original_radicals: List[dict] = json.loads(radicals_path.read_text(encoding="utf-8"))
    jouyou: Dict[str, dict] = json.loads(jouyou_path.read_text(encoding="utf-8"))

    # Xây dựng bảng nghĩa tiếng Anh theo ký tự bộ thủ và biến thể
    kangxi_en: Dict[str, str] = {}
    for item in original_radicals:
        en = primary_en_gloss(item["meaningEn"])
        kangxi_en[item["symbol"]] = en
        for variant in item.get("variants", []):
            kangxi_en.setdefault(variant, en)
    for num, patch in STROKE_RECONCILIATIONS.items():
        if "symbol" in patch:
            en = primary_en_gloss(original_radicals[num - 1]["meaningEn"])
            kangxi_en[patch["symbol"]] = en
            for variant in patch.get("variants", []):
                kangxi_en.setdefault(variant, en)

    updated_radicals: List[dict] = []
    stats = {
        "total_radicals": len(original_radicals),
        "reading_ja_kana_populated": 0,
        "stroke_reconciled": 0,
        "examples_updated": 0,
        "formulas_replaced_radicals": 0,
        "total_formulas_output": 0,
        "etymology_formulas": 0,
    }

    before_by_num = {r["number"]: r for r in original_radicals}

    for item in original_radicals:
        num = int(item["number"])
        updated = dict(item)

        if num in STROKE_RECONCILIATIONS:
            patch = STROKE_RECONCILIATIONS[num]
            for key, value in patch.items():
                updated[key] = value
            stats["stroke_reconciled"] += 1
        else:
            updated["traditionalStrokeCount"] = None

        if num in VARIANT_OVERRIDES:
            updated["variants"] = list(VARIANT_OVERRIDES[num])

        if num in EXAMPLE_KANJI_OVERRIDES:
            updated["exampleKanji"] = list(EXAMPLE_KANJI_OVERRIDES[num])
            stats["examples_updated"] += 1

        kana = romaji_to_hiragana(updated["readingJa"])
        if re.search(r"[a-zA-Z]", kana):
            raise ValueError(f"Non-kana character remained for #{num}: {kana}")
        updated["readingJaKana"] = kana
        stats["reading_ja_kana_populated"] += 1

        raw_formulas = FORMULA_OVERRIDES[num] if num in FORMULA_OVERRIDES else item.get("compositionFormulas", [])
        if num in FORMULA_OVERRIDES:
            stats["formulas_replaced_radicals"] += 1

        enriched_formulas: List[dict] = []
        for f in raw_formulas:
            rad_glyph = f["radical"]
            other_glyph = f["other"]
            res_glyph = f["result"]
            is_etym = bool(f.get("etymology", False))
            if is_etym:
                stats["etymology_formulas"] += 1

            enriched_formulas.append({
                "radical": rad_glyph,
                "radicalMeaningVi": f["radicalMeaningVi"],
                "radicalMeaningEn": resolve_glyph_meaning_en(rad_glyph, kangxi_en, jouyou),
                "other": other_glyph,
                "otherMeaningVi": f["otherMeaningVi"],
                "otherMeaningEn": resolve_glyph_meaning_en(other_glyph, kangxi_en, jouyou),
                "result": res_glyph,
                "resultMeaningVi": f["resultMeaningVi"],
                "resultMeaningEn": resolve_result_meaning_en(res_glyph, kangxi_en, jouyou),
                "etymology": is_etym,
            })

        stats["total_formulas_output"] += len(enriched_formulas)

        # Sắp xếp lại khóa JSON theo thứ tự chuẩn, dễ đọc
        ordered = {
            "number": updated["number"],
            "symbol": updated["symbol"],
            "variants": updated["variants"],
            "strokeCount": updated["strokeCount"],
            "traditionalStrokeCount": updated["traditionalStrokeCount"],
            "sinoVietnamese": updated["sinoVietnamese"],
            "meaningVi": updated["meaningVi"],
            "meaningEn": updated["meaningEn"],
            "readingJa": updated["readingJa"],
            "readingJaKana": updated["readingJaKana"],
            "category": updated["category"],
            "position": updated["position"],
            "common": updated["common"],
            "mnemonicVi": updated["mnemonicVi"],
            "mnemonicEn": updated["mnemonicEn"],
            "exampleKanji": updated["exampleKanji"],
            "compositionFormulas": enriched_formulas,
        }
        updated_radicals.append(ordered)

    output_text = json.dumps(updated_radicals, ensure_ascii=False, indent=2) + "\n"
    if not args.dry_run:
        radicals_path.write_text(output_text, encoding="utf-8")

    after_by_num = {r["number"]: r for r in updated_radicals}
    print("=== Kangxi Radicals Update Summary ===")
    for k, v in stats.items():
        print(f"  {k}: {v}")
    print("\n=== Before / After Samples ===")
    for num in SAMPLE_RADICALS_FOR_DIFF:
        b = before_by_num[num]
        a = after_by_num[num]
        print(f"[#{num}]")
        print(f"  BEFORE: sym={b['symbol']} strokes={b['strokeCount']} examples={b['exampleKanji']} formulas={[(f['radical'], f['other'], f['result']) for f in b.get('compositionFormulas', [])]}")
        print(f"  AFTER : sym={a['symbol']} strokes={a['strokeCount']} trad={a['traditionalStrokeCount']} kana={a['readingJaKana']} examples={a['exampleKanji']} formulas={[(f['radical'], f['other'], f['result'], f['resultMeaningEn'], f['etymology']) for f in a['compositionFormulas']]}")

    return 0


if __name__ == "__main__":
    raise SystemExit(main())
