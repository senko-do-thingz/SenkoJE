# Third-Party Licenses and Notices - SenkoJE

SenkoJE incorporates or builds upon the third-party software libraries, runtimes, dictionaries, and algorithms listed below. All third-party components remain subject to their respective original licenses and copyright notices.

Audit source: `pom.xml`, `mvn dependency:list`, `src/main/resources/`, and `sample-decks/`.

---

## 1. Bundled Runtime and Desktop UI

| Component | Version | License | Source / Copyright |
| ----- | ----- | ----- | ----- |
| Eclipse Temurin / OpenJDK 25 Runtime (`jlink` modules) | 25 LTS | GPL-2.0 with Classpath Exception | Eclipse Adoptium / OpenJDK Contributors |
| OpenJFX (`javafx-base`, `javafx-controls`, `javafx-fxml`, `javafx-graphics`, `javafx-media`) | 25.0.2 | GPL-2.0 with Classpath Exception | OpenJFX / Oracle Corporation and contributors |

Note: Under the Classpath Exception to GPL-2.0, linking SenkoJE against the OpenJDK 25 and OpenJFX 25 runtime modules does not require SenkoJE itself to be licensed under GPL-2.0.

---

## 2. Runtime Maven Dependencies (Bundled in Native Installers)

| Group ID : Artifact ID | Version | License | Purpose |
| ----- | ----- | ----- | ----- |
| `org.xerial:sqlite-jdbc` | 3.49.1.0 | Apache-2.0 (includes SQLite C library in Public Domain) | Local embedded SQLite database driver |
| `org.flywaydb:flyway-core` | 11.7.2 | Apache-2.0 | Local SQLite schema versioning and migrations |
| `com.fasterxml.jackson.core:jackson-databind` | 2.18.3 | Apache-2.0 | JSON serialization and deserialization |
| `com.fasterxml.jackson.core:jackson-core` | 2.18.3 | Apache-2.0 | Streaming JSON parser/generator |
| `com.fasterxml.jackson.core:jackson-annotations` | 2.18.3 | Apache-2.0 | Jackson annotation metadata |
| `com.fasterxml.jackson.datatype:jackson-datatype-jsr310` | 2.18.3 | Apache-2.0 | `java.time` JSON support |
| `com.fasterxml.jackson.dataformat:jackson-dataformat-toml` | 2.15.2 | Apache-2.0 | Transitive dependency of `flyway-core` |
| `org.apache.commons:commons-csv` | 1.13.0 | Apache-2.0 | Offline CSV import and export |
| `commons-io:commons-io` | 2.18.0 | Apache-2.0 | Transitive dependency of `commons-csv` |
| `commons-codec:commons-codec` | 1.17.2 | Apache-2.0 | Transitive dependency of `commons-csv` |
| `com.atilika.kuromoji:kuromoji-core` | 0.9.0 | Apache-2.0 | Offline Japanese morphological analysis engine |
| `com.atilika.kuromoji:kuromoji-ipadic` | 0.9.0 | Apache-2.0 (code) + IPADIC Dictionary License (data) | Kuromoji IPADIC tokenizer and bundled Japanese dictionary |
| `org.slf4j:slf4j-api` | 2.0.17 | MIT License | Logging facade |
| `ch.qos.logback:logback-classic` | 1.5.18 | Dual-licensed EPL-1.0 / LGPL-2.1 (elected: EPL-1.0) | Local file logging implementation |
| `ch.qos.logback:logback-core` | 1.5.18 | Dual-licensed EPL-1.0 / LGPL-2.1 (elected: EPL-1.0) | Core Logback logging framework |

---

## 3. Test-Only Dependencies (Not Bundled in Native Installers)

| Group ID : Artifact ID | Version | License | Purpose |
| ----- | ----- | ----- | ----- |
| `org.junit.jupiter:junit-jupiter` (and `api`, `engine`, `params`) | 5.12.1 | EPL-2.0 | Automated unit and integration tests |
| `org.junit.platform:junit-platform-commons` / `engine` | 1.12.1 | EPL-2.0 | JUnit 5 test execution platform |
| `org.apiguardian:apiguardian-api` | 1.1.2 | Apache-2.0 | API stability annotations for JUnit |
| `org.opentest4j:opentest4j` | 1.3.0 | Apache-2.0 | Open Test Alliance assertion primitives |

---

## 4. Bundled Dictionaries, Datasets, Fonts, and Assets

### 4.1. Kuromoji IPADIC Japanese Dictionary

`com.atilika.kuromoji:kuromoji-ipadic:0.9.0` embeds compiled dictionary binaries derived from **IPADIC (MeCab IPADIC 2.7.0-20070801)**.

* Copyright (c) 2000, 2001, 2002, 2003 Nara Institute of Science and Technology (NAIST). All Rights Reserved.
* Copyright (c) 1996-2000 Information-technology Promotion Agency, Japan (IPA) / ICOT.
* Permission to use, copy, modify, and distribute the IPADIC dictionary data for any purpose without fee is granted under the IPADIC license terms provided the copyright notice and disclaimer are retained.

### 4.2. Bundled Sample Decks

* `sample-decks/ja_n5_essential_100.json`
* `sample-decks/en_b1_collocations.json`

Both sample decks were authored specifically for SenkoJE by `senko-do-thingz` and are licensed under the repository root [LICENSE](LICENSE).

### 4.3. Fonts and Visual Assets

SenkoJE bundles the **Noto Sans JP** Japanese font family (Regular, Medium, Bold OpenType faces) in `src/main/resources/fonts/`:

* `src/main/resources/fonts/NotoSansJP-Regular.otf`
* `src/main/resources/fonts/NotoSansJP-Medium.otf`
* `src/main/resources/fonts/NotoSansJP-Bold.otf`

Attribution and License:

* **Component:** Noto Sans CJK JP / Noto Sans JP (SubsetOTF JP)
* **Copyright:** Copyright (c) 2014-2026 Google LLC and Adobe Inc. (Noto Fonts Contributors)
* **License:** SIL Open Font License, Version 1.1 (OFL-1.1)
* **Source:** `https://github.com/notofonts/noto-cjk`
* Permission is granted, free of charge, to use, study, copy, merge, embed, modify, redistribute, and sell modified and unmodified copies of the Font Software under the terms of SIL OFL 1.1, provided the copyright notice and license terms are retained.

### 4.4. Bundled Offline Kanji Dataset (KANJIDIC2, KRADFILE/RADKFILE, KanjiDictVN, and Unicode Unihan Derived)

* `src/main/resources/kanji/jouyou_kanji.json`

Attribution and License:

* **Component:** Jouyou Kanji Offline Dictionary Dataset (2,136 Jouyou Kanji entries with classical Kangxi main radical numbers, structural component decompositions, canonical English/Vietnamese radical names, Katakana On'yomi and Hiragana Kun'yomi readings, English glosses, Sino-Vietnamese Han-Viet readings, and Vietnamese meanings)
* **Sources / Copyright:**
  * Electronic Dictionary Research and Development Group (EDRDG) - KANJIDIC2 (`https://www.edrdg.org/wiki/index.php/KANJIDIC_Project`, archive: `https://www.edrdg.org/kanjidic/kanjidic2.xml.gz`), Copyright (c) Electronic Dictionary Research and Development Group (EDRDG) and Jim Breen - Creative Commons Attribution-ShareAlike 4.0 International (CC BY-SA 4.0)
  * Electronic Dictionary Research and Development Group (EDRDG) - KRADFILE / RADKFILE (`https://www.edrdg.org/krad/kradinf.html`, archive: `http://ftp.edrdg.org/pub/Nihongo/kradfile-u.gz`), Copyright (c) Electronic Dictionary Research and Development Group (EDRDG) and Jim Breen - Creative Commons Attribution-ShareAlike 4.0 International (CC BY-SA 4.0)
  * KanjiDictVN (`https://github.com/trungnt2910/KanjiDictVN`) - MIT License
  * Unicode Consortium - Unihan Database (`https://www.unicode.org/Public/UCD/latest/ucd/Unihan.zip`) - Unicode License v3
* This dataset is bundled locally and rebuilt reproducibly via `scripts/rebuild_jouyou_kanji_data.py` so all 2,136 Jouyou Kanji resolve instantaneously in both Vietnamese and English without network access.

### 4.5. Bundled Offline Kanji and Radical Stroke Order Datasets (KanjiVG Derived)

* `src/main/resources/kanji/kanji_strokes.json`
* `src/main/resources/kanji/radical_strokes.json`

Attribution and License:

* **Component:** Jouyou Kanji (2,136 entries) and Kangxi Radical / Positional Variant (118 supplemental entries providing 214/214 radical coverage) Handwritten Stroke Order Vector Paths derived from KanjiVG
* **Source / Copyright:** KanjiVG (`https://kanjivg.tagaini.net/` / `https://github.com/KanjiVG/kanjivg`), Copyright (c) 2009-2026 Ulrich Apel and KanjiVG contributors.
* **License:** Creative Commons Attribution-ShareAlike 3.0 Unported (CC BY-SA 3.0)
* Stroke paths are stored as SVG path `d` commands in the standard `109x109` KanjiVG coordinate space (with `radical_strokes.json` generated reproducibly via `scripts/build_radical_strokes.py`) so handwritten stroke order renders and animates 100% offline.

### 4.6. Bundled Offline Bilingual Dictionary Datasets (Japanese and English)

* `src/main/resources/dictionary/ja_dictionary_core.json.gz` (6,443 Japanese entries spanning JLPT N5-N1 covering 100% of all 2,136 Jouyou Kanji)
* `src/main/resources/dictionary/en_dictionary_core.json.gz` (2,400 English entries spanning CEFR A1-C2)

Attribution and License:

* **Component:** Expanded Offline Japanese (JLPT N5-N1) and English (CEFR A1-C2) Bilingual Dictionary Datasets with Vietnamese meanings, English glosses, Furigana/IPA, Han-Viet readings, and example sentences, stored in gzip-compressed JSON format.
* **Open-Licensed Sources / Copyright:**
  * Electronic Dictionary Research and Development Group (EDRDG) - JMdict / `jmdict-simplified` (`https://www.edrdg.org/wiki/index.php/JMdict-EDICT_Dictionary_Project` / `https://github.com/scriptin/jmdict-simplified`) - Creative Commons Attribution-ShareAlike 4.0 International (CC BY-SA 4.0)
  * Free Vietnamese Dictionary Project (FVDP / OVDP, Ho Ngoc Duc, `anhviet109K`) - GNU Free Documentation License (GFDL) / Open Dictionary
  * Princeton University - WordNet 3.0 (`https://wordnet.princeton.edu/`) - WordNet License (offline English definitions in `en_dictionary_core.json.gz`)
  * `open-dict-data/ipa-dict` (`en_US.txt`, `https://github.com/open-dict-data/ipa-dict`) - MIT License
  * Curated SenkoJE core lexical entries and examples authored by `senko-do-thingz` under the repository root [LICENSE](LICENSE).
* **Offline Execution:** Indexed locally inside SQLite FTS5 (`dictionary_entries` and `dictionary_entries_fts`) in a single atomic transaction on first use or dataset version upgrade (`seedIfOutdated`).

---

## 5. Algorithm Attribution

* **FSRS-6 (Free Spaced Repetition Scheduler):** SenkoJE implements the FSRS-6 scheduling model in pure Java (`com.senkoje.domain.fsrs`) based on the published FSRS research and reference specification by Jarrett Ye and the Open Spaced Repetition community.

---

## 6. Key License Reference URLs

* Apache License 2.0: `https://www.apache.org/licenses/LICENSE-2.0`
* MIT License: `https://opensource.org/license/mit`
* Eclipse Public License 1.0: `https://www.eclipse.org/legal/epl-v10.html`
* Eclipse Public License 2.0: `https://www.eclipse.org/legal/epl-2.0/`
* GPL-2.0 with Classpath Exception: `https://openjdk.org/legal/gplv2+ce.html`
* SIL Open Font License 1.1: `https://openfontlicense.org/open-font-license-official-text/`
* Creative Commons Attribution-ShareAlike 3.0: `https://creativecommons.org/licenses/by-sa/3.0/`
* Creative Commons Attribution-ShareAlike 4.0: `https://creativecommons.org/licenses/by-sa/4.0/`
* Unicode License v3: `https://www.unicode.org/license.txt`
