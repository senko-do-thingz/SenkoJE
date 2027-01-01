package com.senkoje.domain.conjugation;

import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Bộ máy chia thể động từ và tính từ tiếng Nhật thuần miền (chỉ dùng JDK).
 * Chia song song mặt chữ (bảo toàn gốc chữ Hán, chỉ biến đổi okurigana) và cách đọc Hiragana,
 * xử lý đầy đủ các quy tắc chuẩn cùng toàn bộ ngoại lệ bắt buộc của tiếng Nhật hiện đại.
 */
public class Conjugator {

    private static final Set<String> HONORIFIC_GODAN_TERMS = Set.of(
            "いらっしゃる",
            "おっしゃる",
            "仰る",
            "仰しゃる",
            "くださる",
            "下さる",
            "なさる",
            "為さる",
            "ござる",
            "御座る"
    );

    private static final Set<String> HONORIFIC_GODAN_READINGS = Set.of(
            "いらっしゃる",
            "おっしゃる",
            "くださる",
            "なさる",
            "ござる"
    );

    private static final Set<String> TOU_KOU_TERMS = Set.of(
            "問う",
            "請う",
            "乞う",
            "とう",
            "こう"
    );

    private static final Set<String> ARU_TERMS = Set.of(
            "ある",
            "有る",
            "在る"
    );

    private static final Set<String> II_EXCEPTION_TERMS = Set.of(
            "いい",
            "良い",
            "好い",
            "善い",
            "かっこいい",
            "カッコいい",
            "格好いい",
            "格好良い"
    );

    /**
     * Chia từ mục tiêu sang thể ngữ pháp yêu cầu và trả về kết quả chuẩn (canonical)
     * kèm quy tắc ngữ pháp đã áp dụng.
     * Lưu ý với {@link WordClass#NA_ADJECTIVE}, {@link ConjugationTarget} lưu gốc từ tính từ đuôi な
     * (ví dụ {@code 静か}, không gồm {@code だ} hay {@code な}), nên {@link ConjugationForm#DICTIONARY}
     * trả về nguyên gốc từ đó cùng quy tắc {@link ConjugationRule#DICTIONARY_BASE}.
     *
     * @param target từ mục tiêu thể từ điển kèm cách đọc Hiragana và nhóm từ
     * @param form thể ngữ pháp cần chia
     * @return kết quả chia thể chuẩn {@link ConjugationResult}
     * @throws IllegalArgumentException nếu thể chia không được hỗ trợ cho nhóm từ hoặc dạng từ không khớp nhóm từ
     */
    public ConjugationResult conjugate(ConjugationTarget target, ConjugationForm form) {
        Objects.requireNonNull(target, "target must not be null");
        Objects.requireNonNull(form, "form must not be null");

        if (!form.isSupportedFor(target.wordClass())) {
            throw new IllegalArgumentException(
                    "Form " + form + " is not supported for word class " + target.wordClass()
            );
        }

        return switch (target.wordClass()) {
            case GODAN -> conjugateGodan(target, form);
            case ICHIDAN -> conjugateIchidan(target, form);
            case SURU -> conjugateSuru(target, form);
            case KURU -> conjugateKuru(target, form);
            case I_ADJECTIVE -> conjugateIAdjective(target, form);
            case NA_ADJECTIVE -> conjugateNaAdjective(target, form);
        };
    }

    /**
     * Chia động từ sang thể mong muốn たい rồi tiếp tục chia như tính từ đuôi い theo thể yêu cầu
     * (ví dụ {@code 食べる -> 食べたくない}, {@code 食べたかった}, {@code 食べたく}).
     *
     * @param target động từ mục tiêu ở thể từ điển
     * @param adjectiveForm thể chia áp dụng cho dạng tính từ đuôi い sau khi gắn たい
     * @return kết quả chia thể chuỗi cuối cùng {@link ConjugationResult}
     * @throws IllegalArgumentException nếu từ mục tiêu không phải động từ hoặc thể tính từ không hợp lệ
     */
    public ConjugationResult conjugateDesireTai(ConjugationTarget target, ConjugationForm adjectiveForm) {
        Objects.requireNonNull(target, "target must not be null");
        Objects.requireNonNull(adjectiveForm, "adjectiveForm must not be null");
        if (!target.wordClass().isVerb()) {
            throw new IllegalArgumentException(
                    "DESIRE_TAI chaining requires a verb target, got: " + target.wordClass()
            );
        }
        return conjugateChained(target, List.of(ConjugationForm.DESIRE_TAI, adjectiveForm));
    }

    /**
     * Thực hiện chia thể theo chuỗi tuần tự nhiều bước thuần Java, tự động suy dẫn nhóm từ trung gian
     * giữa các bước chia kế tiếp nhau.
     * Hỗ trợ chuyển tiếp từ động từ sang {@link WordClass#I_ADJECTIVE} sau {@link ConjugationForm#DESIRE_TAI},
     * và sang {@link WordClass#ICHIDAN} sau {@link ConjugationForm#POTENTIAL}, {@link ConjugationForm#PASSIVE},
     * {@link ConjugationForm#CAUSATIVE} hoặc {@link ConjugationForm#CAUSATIVE_PASSIVE}.
     *
     * @param target từ mục tiêu thể từ điển ban đầu
     * @param forms danh sách không rỗng các thể ngữ pháp cần áp dụng lần lượt
     * @return kết quả chia thể sau bước cuối cùng
     * @throws IllegalArgumentException nếu danh sách rỗng hoặc bước chuyển tiếp không hỗ trợ chia chuỗi
     */
    public ConjugationResult conjugateChained(ConjugationTarget target, List<ConjugationForm> forms) {
        Objects.requireNonNull(target, "target must not be null");
        Objects.requireNonNull(forms, "forms must not be null");
        if (forms.isEmpty()) {
            throw new IllegalArgumentException("forms must not be empty");
        }
        for (ConjugationForm form : forms) {
            Objects.requireNonNull(form, "forms must not contain null elements");
        }

        WordClass currentClass = target.wordClass();
        ConjugationForm previousForm = forms.getFirst();
        ConjugationResult current = conjugate(target, previousForm);

        for (int i = 1; i < forms.size(); i++) {
            WordClass derivedClass = deriveChainedWordClass(currentClass, previousForm);
            ConjugationForm nextForm = forms.get(i);
            ConjugationTarget nextTarget = new ConjugationTarget(current.surface(), current.reading(), derivedClass);
            current = conjugate(nextTarget, nextForm);
            currentClass = derivedClass;
            previousForm = nextForm;
        }
        return current;
    }

    private static WordClass deriveChainedWordClass(WordClass currentClass, ConjugationForm previousForm) {
        if (currentClass.isVerb()) {
            if (previousForm == ConjugationForm.DESIRE_TAI) {
                return WordClass.I_ADJECTIVE;
            }
            if (previousForm == ConjugationForm.POTENTIAL
                    || previousForm == ConjugationForm.PASSIVE
                    || previousForm == ConjugationForm.CAUSATIVE
                    || previousForm == ConjugationForm.CAUSATIVE_PASSIVE) {
                return WordClass.ICHIDAN;
            }
        }
        throw new IllegalArgumentException(
                "Cannot chain conjugation after " + previousForm + " for word class " + currentClass
        );
    }

    private ConjugationResult conjugateGodan(ConjugationTarget target, ConjugationForm form) {
        String term = target.term();
        String reading = target.reading();
        GodanEnding ending = requireValidGodanEnding(term, reading);

        String stemT = term.substring(0, term.length() - 1);
        String stemR = reading.substring(0, reading.length() - 1);

        // Xử lý ngoại lệ nhóm kính ngữ Ngũ đoạn (いらっしゃる, おっしゃる, くださる, なさる, ござる)
        if (isHonorificGodan(term, reading)) {
            switch (form) {
                case POLITE_PRESENT -> {
                    return result(stemT, stemR, "います", ConjugationRule.EXCEPTION_HONORIFIC_GODAN_POLITE);
                }
                case POLITE_NEGATIVE -> {
                    return result(stemT, stemR, "いません", ConjugationRule.EXCEPTION_HONORIFIC_GODAN_POLITE);
                }
                case POLITE_PAST -> {
                    return result(stemT, stemR, "いました", ConjugationRule.EXCEPTION_HONORIFIC_GODAN_POLITE);
                }
                case POLITE_PAST_NEGATIVE -> {
                    return result(stemT, stemR, "いませんでした", ConjugationRule.EXCEPTION_HONORIFIC_GODAN_POLITE);
                }
                case IMPERATIVE -> {
                    return result(stemT, stemR, "い", ConjugationRule.EXCEPTION_HONORIFIC_GODAN_IMPERATIVE);
                }
                case MASU_STEM -> {
                    return result(stemT, stemR, "い", ConjugationRule.EXCEPTION_HONORIFIC_GODAN_POLITE);
                }
                default -> {
                    // Các thể còn lại chia theo quy tắc Ngũ đoạn đuôi る chuẩn
                }
            }
        }

        // Xử lý ngoại lệ ある ở thể phủ định thông thường và quá khứ phủ định thông thường
        if (isAru(term, reading)) {
            if (form == ConjugationForm.PLAIN_NEGATIVE) {
                return new ConjugationResult("ない", "ない", ConjugationRule.EXCEPTION_ARU_NEGATIVE);
            }
            if (form == ConjugationForm.PLAIN_PAST_NEGATIVE) {
                return new ConjugationResult("なかった", "なかった", ConjugationRule.EXCEPTION_ARU_NEGATIVE);
            }
        }

        // Xử lý ngoại lệ 行く (biến âm sokuonbin 行って / 行った / 行ったら thay vì いて / いた)
        if (isIku(term, reading)) {
            switch (form) {
                case TE_FORM -> {
                    return result(stemT, stemR, "って", ConjugationRule.EXCEPTION_IKU_TE_TA);
                }
                case PLAIN_PAST -> {
                    return result(stemT, stemR, "った", ConjugationRule.EXCEPTION_IKU_TE_TA);
                }
                case CONDITIONAL_TARA -> {
                    return result(stemT, stemR, "ったら", ConjugationRule.EXCEPTION_IKU_TE_TA);
                }
                default -> {
                    // Các thể còn lại chia theo quy tắc Ngũ đoạn đuôi く chuẩn
                }
            }
        }

        // Xử lý ngoại lệ 問う / 請う / 乞う (biến âm u-onbin 問うて / 問うた / 問うたら)
        if (isTouOrKou(term, reading)) {
            switch (form) {
                case TE_FORM -> {
                    return result(term, reading, "て", ConjugationRule.EXCEPTION_TOU_KOU_U_ONBIN);
                }
                case PLAIN_PAST -> {
                    return result(term, reading, "た", ConjugationRule.EXCEPTION_TOU_KOU_U_ONBIN);
                }
                case CONDITIONAL_TARA -> {
                    return result(term, reading, "たら", ConjugationRule.EXCEPTION_TOU_KOU_U_ONBIN);
                }
                default -> {
                    // Các thể còn lại chia theo quy tắc Ngũ đoạn đuôi う chuẩn
                }
            }
        }

        return switch (form) {
            case POLITE_PRESENT -> result(stemT, stemR, ending.iRow() + "ます", ConjugationRule.GODAN_I_STEM_MASU);
            case POLITE_NEGATIVE -> result(stemT, stemR, ending.iRow() + "ません", ConjugationRule.GODAN_I_STEM_MASU);
            case POLITE_PAST -> result(stemT, stemR, ending.iRow() + "ました", ConjugationRule.GODAN_I_STEM_MASU);
            case POLITE_PAST_NEGATIVE ->
                    result(stemT, stemR, ending.iRow() + "ませんでした", ConjugationRule.GODAN_I_STEM_MASU);
            case PLAIN_NEGATIVE -> result(stemT, stemR, ending.aRow() + "ない", ConjugationRule.GODAN_A_STEM_NAI);
            case PLAIN_PAST -> result(stemT, stemR, ending.taSuffix(), godanTaRule(ending));
            case PLAIN_PAST_NEGATIVE -> result(stemT, stemR, ending.aRow() + "なかった", ConjugationRule.GODAN_A_STEM_NAI);
            case TE_FORM -> result(stemT, stemR, ending.teSuffix(), godanTeRule(ending));
            case POTENTIAL -> result(stemT, stemR, ending.eRow() + "る", ConjugationRule.GODAN_E_STEM_POTENTIAL);
            case PASSIVE -> result(stemT, stemR, ending.aRow() + "れる", ConjugationRule.GODAN_A_STEM_PASSIVE);
            case CAUSATIVE -> result(stemT, stemR, ending.aRow() + "せる", ConjugationRule.GODAN_A_STEM_CAUSATIVE);
            case CAUSATIVE_PASSIVE ->
                    result(stemT, stemR, ending.aRow() + "せられる", ConjugationRule.GODAN_A_STEM_CAUSATIVE_PASSIVE);
            case VOLITIONAL -> result(stemT, stemR, ending.oRow() + "う", ConjugationRule.GODAN_O_STEM_VOLITIONAL);
            case IMPERATIVE ->
                    result(stemT, stemR, String.valueOf(ending.eRow()), ConjugationRule.GODAN_E_STEM_IMPERATIVE);
            case CONDITIONAL_BA -> result(stemT, stemR, ending.eRow() + "ば", ConjugationRule.GODAN_E_STEM_BA);
            case CONDITIONAL_TARA -> result(stemT, stemR, ending.taSuffix() + "ら", godanTaRule(ending));
            case DESIRE_TAI -> result(stemT, stemR, ending.iRow() + "たい", ConjugationRule.GODAN_I_STEM_TAI);
            case DICTIONARY -> new ConjugationResult(term, reading, ConjugationRule.DICTIONARY_BASE);
            case MASU_STEM ->
                    result(stemT, stemR, String.valueOf(ending.iRow()), ConjugationRule.GODAN_I_STEM_RENYOUKEI);
            case ADVERBIAL, PRENOMINAL -> throw new IllegalArgumentException("Unsupported GODAN form: " + form);
        };
    }

    private ConjugationResult conjugateIchidan(ConjugationTarget target, ConjugationForm form) {
        String term = target.term();
        String reading = target.reading();
        requireValidIchidan(term, reading);

        String stemT = term.substring(0, term.length() - 1);
        String stemR = reading.substring(0, reading.length() - 1);

        if (form == ConjugationForm.IMPERATIVE && isKureru(term, reading)) {
            return new ConjugationResult(stemT, stemR, ConjugationRule.EXCEPTION_KURERU_IMPERATIVE);
        }

        return switch (form) {
            case POLITE_PRESENT -> result(stemT, stemR, "ます", ConjugationRule.ICHIDAN_DROP_RU);
            case POLITE_NEGATIVE -> result(stemT, stemR, "ません", ConjugationRule.ICHIDAN_DROP_RU);
            case POLITE_PAST -> result(stemT, stemR, "ました", ConjugationRule.ICHIDAN_DROP_RU);
            case POLITE_PAST_NEGATIVE -> result(stemT, stemR, "ませんでした", ConjugationRule.ICHIDAN_DROP_RU);
            case PLAIN_NEGATIVE -> result(stemT, stemR, "ない", ConjugationRule.ICHIDAN_DROP_RU);
            case PLAIN_PAST -> result(stemT, stemR, "た", ConjugationRule.ICHIDAN_DROP_RU);
            case PLAIN_PAST_NEGATIVE -> result(stemT, stemR, "なかった", ConjugationRule.ICHIDAN_DROP_RU);
            case TE_FORM -> result(stemT, stemR, "て", ConjugationRule.ICHIDAN_DROP_RU);
            case POTENTIAL -> result(stemT, stemR, "られる", ConjugationRule.ICHIDAN_POTENTIAL_RARERU);
            case PASSIVE -> result(stemT, stemR, "られる", ConjugationRule.ICHIDAN_DROP_RU);
            case CAUSATIVE -> result(stemT, stemR, "させる", ConjugationRule.ICHIDAN_DROP_RU);
            case CAUSATIVE_PASSIVE -> result(stemT, stemR, "させられる", ConjugationRule.ICHIDAN_DROP_RU);
            case VOLITIONAL -> result(stemT, stemR, "よう", ConjugationRule.ICHIDAN_DROP_RU);
            case IMPERATIVE -> result(stemT, stemR, "ろ", ConjugationRule.ICHIDAN_DROP_RU);
            case CONDITIONAL_BA -> result(stemT, stemR, "れば", ConjugationRule.ICHIDAN_DROP_RU);
            case CONDITIONAL_TARA -> result(stemT, stemR, "たら", ConjugationRule.ICHIDAN_DROP_RU);
            case DESIRE_TAI -> result(stemT, stemR, "たい", ConjugationRule.ICHIDAN_DROP_RU);
            case DICTIONARY -> new ConjugationResult(term, reading, ConjugationRule.DICTIONARY_BASE);
            case MASU_STEM -> new ConjugationResult(stemT, stemR, ConjugationRule.ICHIDAN_DROP_RU);
            case ADVERBIAL, PRENOMINAL -> throw new IllegalArgumentException("Unsupported ICHIDAN form: " + form);
        };
    }

    private ConjugationResult conjugateSuru(ConjugationTarget target, ConjugationForm form) {
        String term = target.term();
        String reading = target.reading();
        requireValidSuru(term, reading);

        String prefixT = term.substring(0, term.length() - 2);
        String prefixR = reading.substring(0, reading.length() - 2);

        if (form == ConjugationForm.DICTIONARY) {
            return new ConjugationResult(term, reading, ConjugationRule.DICTIONARY_BASE);
        }

        String suffix = switch (form) {
            case POLITE_PRESENT -> "します";
            case POLITE_NEGATIVE -> "しません";
            case POLITE_PAST -> "しました";
            case POLITE_PAST_NEGATIVE -> "しませんでした";
            case PLAIN_NEGATIVE -> "しない";
            case PLAIN_PAST -> "した";
            case PLAIN_PAST_NEGATIVE -> "しなかった";
            case TE_FORM -> "して";
            case POTENTIAL -> "できる";
            case PASSIVE -> "される";
            case CAUSATIVE -> "させる";
            case CAUSATIVE_PASSIVE -> "させられる";
            case VOLITIONAL -> "しよう";
            case IMPERATIVE -> "しろ";
            case CONDITIONAL_BA -> "すれば";
            case CONDITIONAL_TARA -> "したら";
            case DESIRE_TAI -> "したい";
            case MASU_STEM -> "し";
            default -> throw new IllegalArgumentException("Unsupported SURU form: " + form);
        };
        return result(prefixT, prefixR, suffix, ConjugationRule.SURU_IRREGULAR);
    }

    private ConjugationResult conjugateKuru(ConjugationTarget target, ConjugationForm form) {
        String term = target.term();
        String reading = target.reading();
        requireValidKuru(term, reading);

        boolean usesKanjiStem = term.endsWith("来る");
        String prefixT = term.substring(0, term.length() - 2);
        String prefixR = reading.substring(0, reading.length() - 2);

        // Chọn ký tự cách đọc của chữ 来 (き / こ / く) và phần okurigana tương ứng theo thể
        return switch (form) {
            case POLITE_PRESENT -> kuruResult(prefixT, prefixR, usesKanjiStem, 'き', "ます");
            case POLITE_NEGATIVE -> kuruResult(prefixT, prefixR, usesKanjiStem, 'き', "ません");
            case POLITE_PAST -> kuruResult(prefixT, prefixR, usesKanjiStem, 'き', "ました");
            case POLITE_PAST_NEGATIVE -> kuruResult(prefixT, prefixR, usesKanjiStem, 'き', "ませんでした");
            case PLAIN_NEGATIVE -> kuruResult(prefixT, prefixR, usesKanjiStem, 'こ', "ない");
            case PLAIN_PAST -> kuruResult(prefixT, prefixR, usesKanjiStem, 'き', "た");
            case PLAIN_PAST_NEGATIVE -> kuruResult(prefixT, prefixR, usesKanjiStem, 'こ', "なかった");
            case TE_FORM -> kuruResult(prefixT, prefixR, usesKanjiStem, 'き', "て");
            case POTENTIAL -> kuruResult(prefixT, prefixR, usesKanjiStem, 'こ', "られる");
            case PASSIVE -> kuruResult(prefixT, prefixR, usesKanjiStem, 'こ', "られる");
            case CAUSATIVE -> kuruResult(prefixT, prefixR, usesKanjiStem, 'こ', "させる");
            case CAUSATIVE_PASSIVE -> kuruResult(prefixT, prefixR, usesKanjiStem, 'こ', "させられる");
            case VOLITIONAL -> kuruResult(prefixT, prefixR, usesKanjiStem, 'こ', "よう");
            case IMPERATIVE -> kuruResult(prefixT, prefixR, usesKanjiStem, 'こ', "い");
            case CONDITIONAL_BA -> kuruResult(prefixT, prefixR, usesKanjiStem, 'く', "れば");
            case CONDITIONAL_TARA -> kuruResult(prefixT, prefixR, usesKanjiStem, 'き', "たら");
            case DESIRE_TAI -> kuruResult(prefixT, prefixR, usesKanjiStem, 'き', "たい");
            case DICTIONARY -> new ConjugationResult(term, reading, ConjugationRule.DICTIONARY_BASE);
            case MASU_STEM -> kuruResult(prefixT, prefixR, usesKanjiStem, 'き', "");
            case ADVERBIAL, PRENOMINAL -> throw new IllegalArgumentException("Unsupported KURU form: " + form);
        };
    }

    private ConjugationResult conjugateIAdjective(ConjugationTarget target, ConjugationForm form) {
        String term = target.term();
        String reading = target.reading();
        requireValidIAdjective(term, reading);

        if (form == ConjugationForm.DICTIONARY) {
            return new ConjugationResult(term, reading, ConjugationRule.DICTIONARY_BASE);
        }
        if (form == ConjugationForm.POLITE_PRESENT) {
            return result(term, reading, "です", ConjugationRule.I_ADJECTIVE_POLITE_DESU);
        }
        if (form == ConjugationForm.PRENOMINAL) {
            return new ConjugationResult(term, reading, ConjugationRule.I_ADJECTIVE_PRENOMINAL);
        }

        boolean iiException = isIiException(term, reading);
        String stemT = iiException ? iiInflectedTermStem(term) : term.substring(0, term.length() - 1);
        String stemR = iiException ? iiInflectedReadingStem(reading) : reading.substring(0, reading.length() - 1);
        if (form == ConjugationForm.ADVERBIAL) {
            ConjugationRule adverbialRule = iiException
                    ? ConjugationRule.EXCEPTION_II_YO_STEM
                    : ConjugationRule.I_ADJECTIVE_ADVERBIAL_KU;
            return result(stemT, stemR, "く", adverbialRule);
        }

        ConjugationRule rule = iiException ? ConjugationRule.EXCEPTION_II_YO_STEM : ConjugationRule.I_ADJECTIVE_DROP_I;

        String suffix = switch (form) {
            case POLITE_NEGATIVE -> "くないです";
            case POLITE_PAST -> "かったです";
            case POLITE_PAST_NEGATIVE -> "くなかったです";
            case PLAIN_NEGATIVE -> "くない";
            case PLAIN_PAST -> "かった";
            case PLAIN_PAST_NEGATIVE -> "くなかった";
            case TE_FORM -> "くて";
            case CONDITIONAL_BA -> "ければ";
            case CONDITIONAL_TARA -> "かったら";
            default -> throw new IllegalArgumentException("Unsupported I_ADJECTIVE form: " + form);
        };
        return result(stemT, stemR, suffix, rule);
    }

    private ConjugationResult conjugateNaAdjective(ConjugationTarget target, ConjugationForm form) {
        String stemT = target.term();
        String stemR = target.reading();

        // ConjugationTarget lưu gốc tính từ đuôi な (không kèm だ/な), nên DICTIONARY trả về nguyên gốc từ
        if (form == ConjugationForm.DICTIONARY) {
            return new ConjugationResult(stemT, stemR, ConjugationRule.DICTIONARY_BASE);
        }
        if (form == ConjugationForm.ADVERBIAL) {
            return result(stemT, stemR, "に", ConjugationRule.NA_ADJECTIVE_ADVERBIAL_NI);
        }
        if (form == ConjugationForm.PRENOMINAL) {
            return result(stemT, stemR, "な", ConjugationRule.NA_ADJECTIVE_PRENOMINAL_NA);
        }

        String suffix = switch (form) {
            case POLITE_PRESENT -> "です";
            case POLITE_NEGATIVE -> "じゃないです";
            case POLITE_PAST -> "でした";
            case POLITE_PAST_NEGATIVE -> "じゃなかったです";
            case PLAIN_NEGATIVE -> "じゃない";
            case PLAIN_PAST -> "だった";
            case PLAIN_PAST_NEGATIVE -> "じゃなかった";
            case TE_FORM -> "で";
            case CONDITIONAL_BA -> "なら";
            case CONDITIONAL_TARA -> "だったら";
            default -> throw new IllegalArgumentException("Unsupported NA_ADJECTIVE form: " + form);
        };
        return result(stemT, stemR, suffix, ConjugationRule.NA_ADJECTIVE_COPULA);
    }

    static GodanEnding requireValidGodanEnding(String term, String reading) {
        if (term.length() < 2 || reading.length() < 2) {
            throw new IllegalArgumentException("Godan verb must have at least 2 characters: " + term);
        }
        GodanEnding termEnding = GodanEnding.fromWord(term)
                .orElseThrow(() -> new IllegalArgumentException("Invalid Godan ending for term: " + term));
        GodanEnding readingEnding = GodanEnding.fromWord(reading)
                .orElseThrow(() -> new IllegalArgumentException("Invalid Godan ending for reading: " + reading));
        if (termEnding != readingEnding) {
            throw new IllegalArgumentException(
                    "Term ending " + termEnding + " does not match reading ending " + readingEnding
            );
        }
        return termEnding;
    }

    static void requireValidIchidan(String term, String reading) {
        if (term.length() < 2 || !term.endsWith("る")) {
            throw new IllegalArgumentException("Ichidan verb term must end with る: " + term);
        }
        if (reading.length() < 2 || !reading.endsWith("る")) {
            throw new IllegalArgumentException("Ichidan verb reading must end with る: " + reading);
        }
    }

    static void requireValidSuru(String term, String reading) {
        if (!term.endsWith("する")) {
            throw new IllegalArgumentException("Suru verb term must end with する: " + term);
        }
        if (!reading.endsWith("する")) {
            throw new IllegalArgumentException("Suru verb reading must end with する: " + reading);
        }
    }

    static void requireValidKuru(String term, String reading) {
        if (!term.endsWith("来る") && !term.endsWith("くる")) {
            throw new IllegalArgumentException("Kuru verb term must end with 来る or くる: " + term);
        }
        if (!reading.endsWith("くる")) {
            throw new IllegalArgumentException("Kuru verb reading must end with くる: " + reading);
        }
    }

    static void requireValidIAdjective(String term, String reading) {
        if (term.length() < 2 || !term.endsWith("い")) {
            throw new IllegalArgumentException("I-adjective term must end with い: " + term);
        }
        if (reading.length() < 2 || !reading.endsWith("い")) {
            throw new IllegalArgumentException("I-adjective reading must end with い: " + reading);
        }
    }

    static boolean isHonorificGodan(String term, String reading) {
        return HONORIFIC_GODAN_TERMS.contains(term) && HONORIFIC_GODAN_READINGS.contains(reading);
    }

    static boolean isAru(String term, String reading) {
        return ARU_TERMS.contains(term) && "ある".equals(reading);
    }

    static boolean isIku(String term, String reading) {
        if ("行く".equals(term) || "いく".equals(term) || "ゆく".equals(term)) {
            return "いく".equals(reading) || "ゆく".equals(reading);
        }
        return term.endsWith("行く") && (reading.endsWith("いく") || reading.endsWith("ゆく"));
    }

    static boolean isTouOrKou(String term, String reading) {
        return TOU_KOU_TERMS.contains(term) && ("とう".equals(reading) || "こう".equals(reading));
    }

    static boolean isKureru(String term, String reading) {
        return ("くれる".equals(term) || "呉れる".equals(term)) && "くれる".equals(reading);
    }

    static boolean isIiException(String term, String reading) {
        if (!II_EXCEPTION_TERMS.contains(term)) {
            return false;
        }
        return reading.endsWith("いい") || "よい".equals(reading);
    }

    static String iiInflectedTermStem(String term) {
        if (term.endsWith("いい")) {
            return term.substring(0, term.length() - 2) + "よ";
        }
        // Bảo toàn chữ Hán gốc (ví dụ 良い -> 良, 格好良い -> 格好良)
        return term.substring(0, term.length() - 1);
    }

    static String iiInflectedReadingStem(String reading) {
        if (reading.endsWith("いい")) {
            return reading.substring(0, reading.length() - 2) + "よ";
        }
        return reading.substring(0, reading.length() - 1);
    }

    private static ConjugationResult kuruResult(
            String prefixT,
            String prefixR,
            boolean usesKanjiStem,
            char readingStemKana,
            String suffix
    ) {
        String surface = prefixT + (usesKanjiStem ? "来" : String.valueOf(readingStemKana)) + suffix;
        String reading = prefixR + readingStemKana + suffix;
        return new ConjugationResult(surface, reading, ConjugationRule.KURU_IRREGULAR);
    }

    private static ConjugationResult result(String stemT, String stemR, String suffix, ConjugationRule rule) {
        return new ConjugationResult(stemT + suffix, stemR + suffix, rule);
    }

    private static ConjugationRule godanTeRule(GodanEnding ending) {
        return switch (ending) {
            case U, TSU, RU -> ConjugationRule.GODAN_U_TSU_RU_TE_TTE;
            case KU -> ConjugationRule.GODAN_KU_TE_ITE;
            case GU -> ConjugationRule.GODAN_GU_TE_IDE;
            case SU -> ConjugationRule.GODAN_SU_TE_SHITE;
            case NU, BU, MU -> ConjugationRule.GODAN_NU_BU_MU_TE_NDE;
        };
    }

    private static ConjugationRule godanTaRule(GodanEnding ending) {
        return switch (ending) {
            case U, TSU, RU -> ConjugationRule.GODAN_U_TSU_RU_TA_TTA;
            case KU -> ConjugationRule.GODAN_KU_TA_ITA;
            case GU -> ConjugationRule.GODAN_GU_TA_IDA;
            case SU -> ConjugationRule.GODAN_SU_TA_SHITA;
            case NU, BU, MU -> ConjugationRule.GODAN_NU_BU_MU_TA_NDA;
        };
    }
}
