package com.senkoje.domain.generator;

import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Bộ biến đổi hình thái tiếng Anh thuần miền (chỉ dùng JDK, bất biến và an toàn đa luồng).
 * Xử lý chia số nhiều danh từ, ngôi thứ ba số ít, V-ing, quá khứ đơn/phân từ,
 * so sánh hơn/nhất, mạo từ bất định a/an theo phát âm và hòa hợp chủ ngữ - động từ.
 */
public final class EnglishInflector {

    private static final String TAG_UNCOUNTABLE = "uncountable";
    private static final String TAG_FIRST_PERSON_SINGULAR = "first_person_singular";
    private static final String TAG_THIRD_PERSON_SINGULAR = "third_person_singular";

    private record IrregularVerb(String pastSimple, String pastParticiple) {
    }

    private record IrregularComparison(String comparative, String superlative) {
    }

    private static final Map<String, String> IRREGULAR_PLURALS = Map.ofEntries(
            Map.entry("child", "children"),
            Map.entry("person", "people"),
            Map.entry("man", "men"),
            Map.entry("woman", "women"),
            Map.entry("foot", "feet"),
            Map.entry("tooth", "teeth"),
            Map.entry("mouse", "mice"),
            Map.entry("goose", "geese"),
            Map.entry("ox", "oxen"),
            Map.entry("fish", "fish"),
            Map.entry("sheep", "sheep"),
            Map.entry("deer", "deer"),
            Map.entry("series", "series"),
            Map.entry("species", "species"),
            Map.entry("knife", "knives"),
            Map.entry("life", "lives"),
            Map.entry("leaf", "leaves"),
            Map.entry("wife", "wives"),
            Map.entry("shelf", "shelves"),
            Map.entry("half", "halves"),
            Map.entry("loaf", "loaves"),
            Map.entry("wolf", "wolves"),
            Map.entry("calf", "calves"),
            Map.entry("scarf", "scarves"),
            Map.entry("thief", "thieves"),
            Map.entry("potato", "potatoes"),
            Map.entry("tomato", "tomatoes"),
            Map.entry("hero", "heroes"),
            Map.entry("echo", "echoes"),
            Map.entry("bus", "buses"),
            Map.entry("box", "boxes"),
            Map.entry("class", "classes"),
            Map.entry("watch", "watches"),
            Map.entry("dish", "dishes"),
            Map.entry("city", "cities"),
            Map.entry("quiz", "quizzes"),
            Map.entry("analysis", "analyses"),
            Map.entry("basis", "bases"),
            Map.entry("crisis", "crises"),
            Map.entry("phenomenon", "phenomena"),
            Map.entry("criterion", "criteria")
    );

    /**
     * Tập động từ gấp đôi phụ âm cuối theo quy tắc CVC nhấn âm cuối (chuẩn tiếng Anh Mỹ:
     * không đưa các động từ không nhấn âm cuối như travel, open, listen, visit vào tập này).
     */
    private static final Set<String> CVC_DOUBLING_VERBS = Set.of(
            "run", "sit", "swim", "get", "stop", "plan", "shop", "begin", "put", "cut",
            "chat", "drop", "prefer", "forget", "win", "hit", "set", "let", "jog", "clap",
            "fit", "skip", "slip", "trip", "grab", "nod", "rob", "rub", "shut", "split",
            "spin", "step", "tap", "tip", "wrap", "regret", "admit", "commit", "occur",
            "permit", "submit", "transfer", "control", "pat", "pet", "hug", "dig", "beg",
            "ban", "bet", "bid", "bud", "chop", "clip", "crop", "dip", "drag", "drip",
            "drum", "flap", "flip", "hop", "hum", "jam", "knit", "map", "mop", "nap",
            "pin", "pop", "rip", "rot", "ship", "slam", "slap", "snap", "sob", "spot",
            "stab", "star", "stir", "strap", "strip", "stun", "swap", "tag", "tan",
            "thin", "throb", "top", "trap", "trim", "trot", "tug", "wag", "whip", "zip"
    );

    private static final Map<String, IrregularVerb> IRREGULAR_VERBS = Map.ofEntries(
            Map.entry("be", new IrregularVerb("was", "been")),
            Map.entry("go", new IrregularVerb("went", "gone")),
            Map.entry("eat", new IrregularVerb("ate", "eaten")),
            Map.entry("buy", new IrregularVerb("bought", "bought")),
            Map.entry("see", new IrregularVerb("saw", "seen")),
            Map.entry("write", new IrregularVerb("wrote", "written")),
            Map.entry("read", new IrregularVerb("read", "read")),
            Map.entry("drink", new IrregularVerb("drank", "drunk")),
            Map.entry("come", new IrregularVerb("came", "come")),
            Map.entry("make", new IrregularVerb("made", "made")),
            Map.entry("take", new IrregularVerb("took", "taken")),
            Map.entry("give", new IrregularVerb("gave", "given")),
            Map.entry("get", new IrregularVerb("got", "got")),
            Map.entry("have", new IrregularVerb("had", "had")),
            Map.entry("do", new IrregularVerb("did", "done")),
            Map.entry("say", new IrregularVerb("said", "said")),
            Map.entry("know", new IrregularVerb("knew", "known")),
            Map.entry("think", new IrregularVerb("thought", "thought")),
            Map.entry("find", new IrregularVerb("found", "found")),
            Map.entry("tell", new IrregularVerb("told", "told")),
            Map.entry("become", new IrregularVerb("became", "become")),
            Map.entry("leave", new IrregularVerb("left", "left")),
            Map.entry("feel", new IrregularVerb("felt", "felt")),
            Map.entry("bring", new IrregularVerb("brought", "brought")),
            Map.entry("begin", new IrregularVerb("began", "begun")),
            Map.entry("keep", new IrregularVerb("kept", "kept")),
            Map.entry("hold", new IrregularVerb("held", "held")),
            Map.entry("stand", new IrregularVerb("stood", "stood")),
            Map.entry("hear", new IrregularVerb("heard", "heard")),
            Map.entry("meet", new IrregularVerb("met", "met")),
            Map.entry("run", new IrregularVerb("ran", "run")),
            Map.entry("pay", new IrregularVerb("paid", "paid")),
            Map.entry("sit", new IrregularVerb("sat", "sat")),
            Map.entry("speak", new IrregularVerb("spoke", "spoken")),
            Map.entry("grow", new IrregularVerb("grew", "grown")),
            Map.entry("lose", new IrregularVerb("lost", "lost")),
            Map.entry("fall", new IrregularVerb("fell", "fallen")),
            Map.entry("send", new IrregularVerb("sent", "sent")),
            Map.entry("build", new IrregularVerb("built", "built")),
            Map.entry("understand", new IrregularVerb("understood", "understood")),
            Map.entry("draw", new IrregularVerb("drew", "drawn")),
            Map.entry("break", new IrregularVerb("broke", "broken")),
            Map.entry("spend", new IrregularVerb("spent", "spent")),
            Map.entry("drive", new IrregularVerb("drove", "driven")),
            Map.entry("wear", new IrregularVerb("wore", "worn")),
            Map.entry("choose", new IrregularVerb("chose", "chosen")),
            Map.entry("sleep", new IrregularVerb("slept", "slept")),
            Map.entry("swim", new IrregularVerb("swam", "swum")),
            Map.entry("sing", new IrregularVerb("sang", "sung")),
            Map.entry("teach", new IrregularVerb("taught", "taught")),
            Map.entry("catch", new IrregularVerb("caught", "caught")),
            Map.entry("fly", new IrregularVerb("flew", "flown")),
            Map.entry("forget", new IrregularVerb("forgot", "forgotten")),
            Map.entry("win", new IrregularVerb("won", "won")),
            Map.entry("sell", new IrregularVerb("sold", "sold")),
            Map.entry("put", new IrregularVerb("put", "put")),
            Map.entry("cost", new IrregularVerb("cost", "cost")),
            Map.entry("wake", new IrregularVerb("woke", "woken")),
            Map.entry("ride", new IrregularVerb("rode", "ridden")),
            Map.entry("throw", new IrregularVerb("threw", "thrown")),
            Map.entry("cut", new IrregularVerb("cut", "cut")),
            Map.entry("let", new IrregularVerb("let", "let")),
            Map.entry("set", new IrregularVerb("set", "set")),
            Map.entry("mean", new IrregularVerb("meant", "meant")),
            Map.entry("bite", new IrregularVerb("bit", "bitten")),
            Map.entry("hide", new IrregularVerb("hid", "hidden")),
            Map.entry("shake", new IrregularVerb("shook", "shaken")),
            Map.entry("steal", new IrregularVerb("stole", "stolen")),
            Map.entry("shine", new IrregularVerb("shone", "shone")),
            Map.entry("freeze", new IrregularVerb("froze", "frozen")),
            Map.entry("lend", new IrregularVerb("lent", "lent")),
            Map.entry("shut", new IrregularVerb("shut", "shut")),
            Map.entry("hurt", new IrregularVerb("hurt", "hurt")),
            Map.entry("hit", new IrregularVerb("hit", "hit")),
            Map.entry("feed", new IrregularVerb("fed", "fed")),
            Map.entry("fight", new IrregularVerb("fought", "fought")),
            Map.entry("beat", new IrregularVerb("beat", "beaten")),
            Map.entry("bend", new IrregularVerb("bent", "bent")),
            Map.entry("bet", new IrregularVerb("bet", "bet")),
            Map.entry("blow", new IrregularVerb("blew", "blown")),
            Map.entry("deal", new IrregularVerb("dealt", "dealt")),
            Map.entry("dig", new IrregularVerb("dug", "dug")),
            Map.entry("hang", new IrregularVerb("hung", "hung")),
            Map.entry("lay", new IrregularVerb("laid", "laid")),
            Map.entry("lead", new IrregularVerb("led", "led")),
            Map.entry("lie", new IrregularVerb("lay", "lain")),
            Map.entry("light", new IrregularVerb("lit", "lit")),
            Map.entry("ring", new IrregularVerb("rang", "rung")),
            Map.entry("rise", new IrregularVerb("rose", "risen")),
            Map.entry("seek", new IrregularVerb("sought", "sought")),
            Map.entry("shoot", new IrregularVerb("shot", "shot")),
            Map.entry("show", new IrregularVerb("showed", "shown")),
            Map.entry("sink", new IrregularVerb("sank", "sunk")),
            Map.entry("slide", new IrregularVerb("slid", "slid")),
            Map.entry("split", new IrregularVerb("split", "split")),
            Map.entry("spread", new IrregularVerb("spread", "spread")),
            Map.entry("stick", new IrregularVerb("stuck", "stuck")),
            Map.entry("strike", new IrregularVerb("struck", "struck")),
            Map.entry("swear", new IrregularVerb("swore", "sworn")),
            Map.entry("sweep", new IrregularVerb("swept", "swept")),
            Map.entry("tear", new IrregularVerb("tore", "torn"))
    );

    private static final Map<String, IrregularComparison> SHORT_AND_IRREGULAR_ADJECTIVES = Map.ofEntries(
            // Tính từ so sánh bất quy tắc
            Map.entry("good", new IrregularComparison("better", "best")),
            Map.entry("well", new IrregularComparison("better", "best")),
            Map.entry("bad", new IrregularComparison("worse", "worst")),
            Map.entry("far", new IrregularComparison("farther", "farthest")),
            Map.entry("little", new IrregularComparison("less", "least")),
            Map.entry("much", new IrregularComparison("more", "most")),
            Map.entry("many", new IrregularComparison("more", "most")),
            // Tính từ ngắn gấp đôi phụ âm cuối (CVC)
            Map.entry("big", new IrregularComparison("bigger", "biggest")),
            Map.entry("hot", new IrregularComparison("hotter", "hottest")),
            Map.entry("thin", new IrregularComparison("thinner", "thinnest")),
            Map.entry("sad", new IrregularComparison("sadder", "saddest")),
            Map.entry("fat", new IrregularComparison("fatter", "fattest")),
            Map.entry("wet", new IrregularComparison("wetter", "wettest")),
            Map.entry("red", new IrregularComparison("redder", "reddest")),
            Map.entry("fit", new IrregularComparison("fitter", "fittest")),
            Map.entry("flat", new IrregularComparison("flatter", "flattest")),
            Map.entry("slim", new IrregularComparison("slimmer", "slimmest")),
            // Tính từ hai âm tiết tận cùng -y
            Map.entry("happy", new IrregularComparison("happier", "happiest")),
            Map.entry("busy", new IrregularComparison("busier", "busiest")),
            Map.entry("easy", new IrregularComparison("easier", "easiest")),
            Map.entry("heavy", new IrregularComparison("heavier", "heaviest")),
            Map.entry("early", new IrregularComparison("earlier", "earliest")),
            Map.entry("friendly", new IrregularComparison("friendlier", "friendliest")),
            Map.entry("lucky", new IrregularComparison("luckier", "luckiest")),
            Map.entry("funny", new IrregularComparison("funnier", "funniest")),
            Map.entry("pretty", new IrregularComparison("prettier", "prettiest")),
            Map.entry("dirty", new IrregularComparison("dirtier", "dirtiest")),
            Map.entry("angry", new IrregularComparison("angrier", "angriest")),
            Map.entry("hungry", new IrregularComparison("hungrier", "hungriest")),
            Map.entry("healthy", new IrregularComparison("healthier", "healthiest")),
            Map.entry("noisy", new IrregularComparison("noisier", "noisiest")),
            Map.entry("lazy", new IrregularComparison("lazier", "laziest")),
            Map.entry("sunny", new IrregularComparison("sunnier", "sunniest")),
            Map.entry("rainy", new IrregularComparison("rainier", "rainiest")),
            Map.entry("tidy", new IrregularComparison("tidier", "tidiest")),
            Map.entry("tasty", new IrregularComparison("tastier", "tastiest")),
            Map.entry("spicy", new IrregularComparison("spicier", "spiciest")),
            Map.entry("tiny", new IrregularComparison("tinier", "tiniest")),
            Map.entry("cozy", new IrregularComparison("cozier", "coziest")),
            // Tính từ ngắn tận cùng -e
            Map.entry("nice", new IrregularComparison("nicer", "nicest")),
            Map.entry("large", new IrregularComparison("larger", "largest")),
            Map.entry("safe", new IrregularComparison("safer", "safest")),
            Map.entry("late", new IrregularComparison("later", "latest")),
            Map.entry("close", new IrregularComparison("closer", "closest")),
            Map.entry("wide", new IrregularComparison("wider", "widest")),
            Map.entry("wise", new IrregularComparison("wiser", "wisest")),
            Map.entry("fine", new IrregularComparison("finer", "finest")),
            Map.entry("cute", new IrregularComparison("cuter", "cutest")),
            Map.entry("brave", new IrregularComparison("braver", "bravest")),
            Map.entry("pure", new IrregularComparison("purer", "purest")),
            Map.entry("rare", new IrregularComparison("rarer", "rarest")),
            Map.entry("huge", new IrregularComparison("huger", "hugest")),
            Map.entry("simple", new IrregularComparison("simpler", "simplest")),
            Map.entry("gentle", new IrregularComparison("gentler", "gentlest")),
            // Tính từ ngắn 1 âm tiết và 2 âm tiết phổ biến dùng -er / -est
            Map.entry("fast", new IrregularComparison("faster", "fastest")),
            Map.entry("slow", new IrregularComparison("slower", "slowest")),
            Map.entry("tall", new IrregularComparison("taller", "tallest")),
            Map.entry("short", new IrregularComparison("shorter", "shortest")),
            Map.entry("old", new IrregularComparison("older", "oldest")),
            Map.entry("young", new IrregularComparison("younger", "youngest")),
            Map.entry("new", new IrregularComparison("newer", "newest")),
            Map.entry("cold", new IrregularComparison("colder", "coldest")),
            Map.entry("warm", new IrregularComparison("warmer", "warmest")),
            Map.entry("cool", new IrregularComparison("cooler", "coolest")),
            Map.entry("cheap", new IrregularComparison("cheaper", "cheapest")),
            Map.entry("small", new IrregularComparison("smaller", "smallest")),
            Map.entry("long", new IrregularComparison("longer", "longest")),
            Map.entry("high", new IrregularComparison("higher", "highest")),
            Map.entry("low", new IrregularComparison("lower", "lowest")),
            Map.entry("clean", new IrregularComparison("cleaner", "cleanest")),
            Map.entry("quiet", new IrregularComparison("quieter", "quietest")),
            Map.entry("strong", new IrregularComparison("stronger", "strongest")),
            Map.entry("weak", new IrregularComparison("weaker", "weakest")),
            Map.entry("bright", new IrregularComparison("brighter", "brightest")),
            Map.entry("dark", new IrregularComparison("darker", "darkest")),
            Map.entry("hard", new IrregularComparison("harder", "hardest")),
            Map.entry("soft", new IrregularComparison("softer", "softest")),
            Map.entry("rich", new IrregularComparison("richer", "richest")),
            Map.entry("poor", new IrregularComparison("poorer", "poorest")),
            Map.entry("sweet", new IrregularComparison("sweeter", "sweetest")),
            Map.entry("fresh", new IrregularComparison("fresher", "freshest")),
            Map.entry("light", new IrregularComparison("lighter", "lightest")),
            Map.entry("quick", new IrregularComparison("quicker", "quickest")),
            Map.entry("smart", new IrregularComparison("smarter", "smartest")),
            Map.entry("kind", new IrregularComparison("kinder", "kindest")),
            Map.entry("deep", new IrregularComparison("deeper", "deepest")),
            Map.entry("sharp", new IrregularComparison("sharper", "sharpest")),
            Map.entry("loud", new IrregularComparison("louder", "loudest")),
            Map.entry("calm", new IrregularComparison("calmer", "calmest")),
            Map.entry("clear", new IrregularComparison("clearer", "clearest")),
            Map.entry("dry", new IrregularComparison("drier", "driest")),
            Map.entry("great", new IrregularComparison("greater", "greatest")),
            Map.entry("narrow", new IrregularComparison("narrower", "narrowest")),
            Map.entry("clever", new IrregularComparison("cleverer", "cleverest"))
    );

    /** Các từ bắt đầu bằng phụ âm (hoặc h câm) nhưng phát âm bằng nguyên âm nên dùng "an". */
    private static final Set<String> AN_EXCEPTIONS = Set.of(
            "hour", "hours", "hourly",
            "honest", "honestly", "honesty",
            "honor", "honour", "honorable", "honourable", "honorary",
            "heir", "heiress",
            "herb", "herbal",
            "mba", "mp3", "mp4", "mri", "x-ray", "xray", "ngo", "html", "fbi", "sos", "sms", "lcd", "led"
    );

    /** Các từ bắt đầu bằng chữ cái nguyên âm nhưng phát âm phụ âm /ju:/ hoặc /w/ nên dùng "a". */
    private static final Set<String> A_EXCEPTIONS = Set.of(
            "university", "uniform", "unique", "useful", "user", "unit", "union",
            "universe", "universal", "unanimous", "unicorn", "usage", "usual", "usually",
            "utility", "ukulele", "utensil",
            "european", "euro", "eulogy", "euphemism",
            "one", "once", "url", "usb"
    );

    /**
     * Điều phối biến đổi hình thái tiếng Anh cho toàn bộ 11 dạng của {@link EnglishInflectionForm}.
     *
     * @param word từ nguyên mẫu cần biến đổi
     * @param form dạng hình thái cần áp dụng
     * @param wordTags tập nhãn ngữ nghĩa của từ (ví dụ uncountable)
     * @param agreementSubjectTags tập nhãn chủ ngữ dùng cho hòa hợp động từ (có thể rỗng)
     * @return chuỗi từ đã được biến đổi hình thái
     */
    public String inflect(
            String word,
            EnglishInflectionForm form,
            Set<String> wordTags,
            Set<String> agreementSubjectTags
    ) {
        String trimmed = requireNonBlank(word, "word");
        Objects.requireNonNull(form, "form must not be null");
        Set<String> safeWordTags = wordTags == null ? Set.of() : wordTags;
        Set<String> safeSubjectTags = agreementSubjectTags == null ? Set.of() : agreementSubjectTags;

        return switch (form) {
            case BASE -> trimmed;
            case PLURAL -> pluralize(trimmed, safeWordTags);
            case THIRD_PERSON_SINGULAR -> thirdPersonSingular(trimmed);
            case PRESENT_PARTICIPLE -> presentParticiple(trimmed);
            case PAST_SIMPLE -> pastSimple(trimmed);
            case PAST_PARTICIPLE -> pastParticiple(trimmed);
            case PRESENT_AGREE -> agreePresent(trimmed, safeSubjectTags);
            case PAST_BE_AGREE -> agreeBePast(safeSubjectTags);
            case ARTICLE_INDEFINITE -> withIndefiniteArticle(trimmed, safeWordTags);
            case COMPARATIVE -> comparative(trimmed);
            case SUPERLATIVE -> superlative(trimmed);
        };
    }

    /**
     * Chuyển danh từ tiếng Anh sang dạng số nhiều, giữ nguyên nếu danh từ mang nhãn {@code uncountable}.
     *
     * @param noun danh từ số ít dạng nguyên mẫu
     * @param tags tập nhãn ngữ nghĩa của danh từ (có thể null hoặc rỗng)
     * @return dạng số nhiều của danh từ
     */
    public String pluralize(String noun, Set<String> tags) {
        String trimmed = requireNonBlank(noun, "noun");
        if (tags != null && tags.contains(TAG_UNCOUNTABLE)) {
            return trimmed;
        }
        String lower = trimmed.toLowerCase(Locale.ROOT);
        String irregular = IRREGULAR_PLURALS.get(lower);
        if (irregular != null) {
            return preserveInitialCase(trimmed, irregular);
        }
        if (endsWithConsonantY(lower)) {
            return trimmed.substring(0, trimmed.length() - 1) + "ies";
        }
        if (lower.endsWith("s") || lower.endsWith("sh") || lower.endsWith("ch")
                || lower.endsWith("x") || lower.endsWith("z")) {
            return trimmed + "es";
        }
        return trimmed + "s";
    }

    /**
     * Chia động từ tiếng Anh ở ngôi thứ ba số ít thì hiện tại đơn.
     *
     * @param verb động từ nguyên mẫu
     * @return động từ đã chia ngôi thứ ba số ít
     */
    public String thirdPersonSingular(String verb) {
        String trimmed = requireNonBlank(verb, "verb");
        String lower = trimmed.toLowerCase(Locale.ROOT);
        return switch (lower) {
            case "be" -> preserveInitialCase(trimmed, "is");
            case "have" -> preserveInitialCase(trimmed, "has");
            case "do" -> preserveInitialCase(trimmed, "does");
            case "go" -> preserveInitialCase(trimmed, "goes");
            default -> {
                if (endsWithConsonantY(lower)) {
                    yield trimmed.substring(0, trimmed.length() - 1) + "ies";
                }
                if (lower.endsWith("s") || lower.endsWith("sh") || lower.endsWith("ch")
                        || lower.endsWith("x") || lower.endsWith("z") || lower.endsWith("o")) {
                    yield trimmed + "es";
                }
                yield trimmed + "s";
            }
        };
    }

    /**
     * Chia hiện tại phân từ / danh động từ (V-ing) tuân theo tập gấp đôi phụ âm chuẩn và bỏ -e câm.
     *
     * @param verb động từ nguyên mẫu
     * @return động từ dạng V-ing
     */
    public String presentParticiple(String verb) {
        String trimmed = requireNonBlank(verb, "verb");
        String lower = trimmed.toLowerCase(Locale.ROOT);
        return switch (lower) {
            case "be" -> preserveInitialCase(trimmed, "being");
            case "die" -> preserveInitialCase(trimmed, "dying");
            case "lie" -> preserveInitialCase(trimmed, "lying");
            case "tie" -> preserveInitialCase(trimmed, "tying");
            case "vie" -> preserveInitialCase(trimmed, "vying");
            default -> {
                if (CVC_DOUBLING_VERBS.contains(lower)) {
                    yield trimmed + trimmed.charAt(trimmed.length() - 1) + "ing";
                }
                if (lower.endsWith("e")
                        && lower.length() > 2
                        && !lower.endsWith("ee")
                        && !lower.endsWith("ye")
                        && !lower.endsWith("oe")) {
                    yield trimmed.substring(0, trimmed.length() - 1) + "ing";
                }
                yield trimmed + "ing";
            }
        };
    }

    /**
     * Chia động từ ở thì quá khứ đơn (V2), ưu tiên bảng bất quy tắc trước quy tắc thêm -ed.
     *
     * @param verb động từ nguyên mẫu
     * @return dạng quá khứ đơn của động từ
     */
    public String pastSimple(String verb) {
        String trimmed = requireNonBlank(verb, "verb");
        String lower = trimmed.toLowerCase(Locale.ROOT);
        IrregularVerb irregular = IRREGULAR_VERBS.get(lower);
        if (irregular != null) {
            return preserveInitialCase(trimmed, irregular.pastSimple());
        }
        return regularPast(trimmed, lower);
    }

    /**
     * Chia quá khứ phân từ (V3), ưu tiên bảng bất quy tắc trước quy tắc thêm -ed.
     *
     * @param verb động từ nguyên mẫu
     * @return dạng quá khứ phân từ của động từ
     */
    public String pastParticiple(String verb) {
        String trimmed = requireNonBlank(verb, "verb");
        String lower = trimmed.toLowerCase(Locale.ROOT);
        IrregularVerb irregular = IRREGULAR_VERBS.get(lower);
        if (irregular != null) {
            return preserveInitialCase(trimmed, irregular.pastParticiple());
        }
        return regularPast(trimmed, lower);
    }

    /**
     * Chuyển tính từ sang dạng so sánh hơn (-er hoặc "more + tính từ").
     *
     * @param adj tính từ nguyên mẫu
     * @return dạng so sánh hơn
     */
    public String comparative(String adj) {
        String trimmed = requireNonBlank(adj, "adj");
        String lower = trimmed.toLowerCase(Locale.ROOT);
        IrregularComparison entry = SHORT_AND_IRREGULAR_ADJECTIVES.get(lower);
        if (entry != null) {
            return preserveInitialCase(trimmed, entry.comparative());
        }
        return "more " + trimmed;
    }

    /**
     * Chuyển tính từ sang dạng so sánh nhất (-est hoặc "most + tính từ").
     *
     * @param adj tính từ nguyên mẫu
     * @return dạng so sánh nhất
     */
    public String superlative(String adj) {
        String trimmed = requireNonBlank(adj, "adj");
        String lower = trimmed.toLowerCase(Locale.ROOT);
        IrregularComparison entry = SHORT_AND_IRREGULAR_ADJECTIVES.get(lower);
        if (entry != null) {
            return preserveInitialCase(trimmed, entry.superlative());
        }
        return "most " + trimmed;
    }

    /**
     * Chọn mạo từ bất định {@code a} hoặc {@code an} dựa trên âm đầu của danh từ / cụm danh từ.
     *
     * @param nounPhrase danh từ hoặc cụm danh từ bắt đầu sau mạo từ
     * @return {@code "an"} hoặc {@code "a"}
     */
    public String indefiniteArticle(String nounPhrase) {
        String trimmed = requireNonBlank(nounPhrase, "nounPhrase");
        String firstToken = extractLeadingWordLower(trimmed);
        if (firstToken.isEmpty()) {
            return "a";
        }
        if (AN_EXCEPTIONS.contains(firstToken)) {
            return "an";
        }
        if (A_EXCEPTIONS.contains(firstToken)) {
            return "a";
        }
        int hyphenIndex = firstToken.indexOf('-');
        if (hyphenIndex > 0) {
            String prefix = firstToken.substring(0, hyphenIndex);
            if (AN_EXCEPTIONS.contains(prefix)) {
                return "an";
            }
            if (A_EXCEPTIONS.contains(prefix)) {
                return "a";
            }
        }
        return isVowel(firstToken.charAt(0)) ? "an" : "a";
    }

    /**
     * Ghép mạo từ bất định {@code a}/{@code an} trước danh từ đếm được,
     * hoặc trả về danh từ trần nếu mang nhãn {@code uncountable}.
     *
     * @param noun danh từ số ít hoặc không đếm được
     * @param tags tập nhãn ngữ nghĩa của danh từ (có thể null hoặc rỗng)
     * @return cụm danh từ đã gắn mạo từ bất định (hoặc nguyên danh từ nếu không đếm được)
     */
    public String withIndefiniteArticle(String noun, Set<String> tags) {
        String trimmed = requireNonBlank(noun, "noun");
        if (tags != null && tags.contains(TAG_UNCOUNTABLE)) {
            return trimmed;
        }
        return indefiniteArticle(trimmed) + " " + trimmed;
    }

    /**
     * Chia động từ ở thì hiện tại đơn hòa hợp với nhãn ngôi/số của chủ ngữ.
     *
     * @param verb động từ nguyên mẫu (be, do, have hoặc động từ thường)
     * @param subjectTags tập nhãn chủ ngữ (first_person_singular, second_person, third_person_singular, plural_subject)
     * @return dạng động từ hiện tại đã hòa hợp chủ ngữ
     */
    public String agreePresent(String verb, Set<String> subjectTags) {
        String trimmed = requireNonBlank(verb, "verb");
        String lower = trimmed.toLowerCase(Locale.ROOT);
        boolean isFirstSingular = subjectTags != null && subjectTags.contains(TAG_FIRST_PERSON_SINGULAR);
        boolean isThirdSingular = subjectTags != null && subjectTags.contains(TAG_THIRD_PERSON_SINGULAR);

        if ("be".equals(lower)) {
            if (isFirstSingular) {
                return preserveInitialCase(trimmed, "am");
            }
            if (isThirdSingular) {
                return preserveInitialCase(trimmed, "is");
            }
            return preserveInitialCase(trimmed, "are");
        }
        if ("do".equals(lower)) {
            return isThirdSingular ? preserveInitialCase(trimmed, "does") : preserveInitialCase(trimmed, "do");
        }
        if ("have".equals(lower)) {
            return isThirdSingular ? preserveInitialCase(trimmed, "has") : preserveInitialCase(trimmed, "have");
        }
        return isThirdSingular ? thirdPersonSingular(trimmed) : trimmed;
    }

    /**
     * Chia động từ {@code to be} ở thì quá khứ đơn ({@code was} hoặc {@code were})
     * theo nhãn ngôi/số của chủ ngữ.
     *
     * @param subjectTags tập nhãn chủ ngữ
     * @return {@code "was"} cho ngôi thứ nhất/ba số ít, ngược lại {@code "were"}
     */
    public String agreeBePast(Set<String> subjectTags) {
        if (subjectTags != null
                && (subjectTags.contains(TAG_FIRST_PERSON_SINGULAR)
                        || subjectTags.contains(TAG_THIRD_PERSON_SINGULAR))) {
            return "was";
        }
        return "were";
    }

    /**
     * Viết hoa chữ cái đầu tiên của câu tiếng Anh trong khi vẫn giữ nguyên đại từ {@code "I"}
     * và các chữ cái còn lại trong chuỗi.
     *
     * @param text chuỗi văn bản cần viết hoa đầu câu
     * @return chuỗi đã viết hoa chữ cái đầu tiên
     */
    public static String capitalizeSentence(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        for (int index = 0; index < text.length(); ) {
            int codePoint = text.codePointAt(index);
            if (Character.isLetter(codePoint)) {
                int upper = Character.toUpperCase(codePoint);
                if (upper == codePoint) {
                    return text;
                }
                StringBuilder builder = new StringBuilder(text.length());
                builder.append(text, 0, index);
                builder.appendCodePoint(upper);
                builder.append(text, index + Character.charCount(codePoint), text.length());
                return builder.toString();
            }
            index += Character.charCount(codePoint);
        }
        return text;
    }

    private static String regularPast(String trimmed, String lower) {
        if (lower.endsWith("e")) {
            return trimmed + "d";
        }
        if (endsWithConsonantY(lower)) {
            return trimmed.substring(0, trimmed.length() - 1) + "ied";
        }
        if (CVC_DOUBLING_VERBS.contains(lower)) {
            return trimmed + trimmed.charAt(trimmed.length() - 1) + "ed";
        }
        return trimmed + "ed";
    }

    private static boolean endsWithConsonantY(String lower) {
        return lower.length() >= 2
                && lower.endsWith("y")
                && !isVowel(lower.charAt(lower.length() - 2));
    }

    private static boolean isVowel(char ch) {
        return ch == 'a' || ch == 'e' || ch == 'i' || ch == 'o' || ch == 'u';
    }

    private static String extractLeadingWordLower(String text) {
        int start = 0;
        int len = text.length();
        while (start < len && !Character.isLetterOrDigit(text.charAt(start))) {
            start++;
        }
        int end = start;
        while (end < len) {
            char ch = text.charAt(end);
            if (Character.isWhitespace(ch)) {
                break;
            }
            end++;
        }
        while (end > start && !Character.isLetterOrDigit(text.charAt(end - 1))) {
            end--;
        }
        return text.substring(start, end).toLowerCase(Locale.ROOT);
    }

    private static String preserveInitialCase(String source, String target) {
        if (source.isEmpty() || target.isEmpty()) {
            return target;
        }
        if (Character.isUpperCase(source.charAt(0))) {
            return Character.toUpperCase(target.charAt(0)) + target.substring(1);
        }
        return target;
    }

    private static String requireNonBlank(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " must not be null or blank");
        }
        return value.trim();
    }
}
