package com.senkoje.domain.generator;

import com.senkoje.domain.conjugation.ConjugationForm;
import com.senkoje.domain.conjugation.ConjugationResult;
import com.senkoje.domain.conjugation.ConjugationTarget;
import com.senkoje.domain.conjugation.Conjugator;
import com.senkoje.domain.conjugation.WordClass;
import com.senkoje.domain.model.ProficiencyLevel;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.random.RandomGenerator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Bộ máy sinh câu ví dụ thuần miền (chỉ dùng JDK và các kiểu thuộc com.senkoje.domain.*).
 * Hỗ trợ lọc từ vựng theo giới hạn trình độ, nhóm tùy chọn nguyên tử, khung ngữ nghĩa động từ,
 * chia thể song song mặt chữ/cách đọc qua Conjugator và lọc danh sách chặn.
 */
public class SentenceGenerator {

    private static final int MAX_GENERATION_ATTEMPTS = 32;
    private static final Pattern PLACEHOLDER_PATTERN = Pattern.compile("\\{([A-Za-z0-9_]+)(?:\\|([^}]*))?\\}");

    private final Conjugator conjugator;
    private final EnglishInflector englishInflector;
    private final List<SentenceTemplate> templates;
    private final Map<String, List<SentenceTemplate>> templatesByGrammarPoint;
    private final List<LexiconEntry> lexicon;
    private final Set<String> blocklist;

    /**
     * Khởi tạo bộ sinh câu bất biến với bộ chia thể tiếng Nhật, danh sách mẫu câu,
     * kho từ vựng và danh sách chặn (tự khởi tạo {@link EnglishInflector} mặc định).
     *
     * @param conjugator bộ máy chia thể động từ và tính từ thuần miền
     * @param templates danh sách mẫu câu đã xác thực
     * @param lexicon danh sách mục từ vựng đã xác thực
     * @param blocklist tập các chuỗi câu hoàn chỉnh bị chặn (có thể rỗng)
     */
    public SentenceGenerator(
            Conjugator conjugator,
            List<SentenceTemplate> templates,
            List<LexiconEntry> lexicon,
            Set<String> blocklist
    ) {
        this(conjugator, new EnglishInflector(), templates, lexicon, blocklist);
    }

    /**
     * Khởi tạo bộ sinh câu bất biến với cả bộ chia thể tiếng Nhật và bộ biến đổi hình thái tiếng Anh.
     *
     * @param conjugator bộ máy chia thể tiếng Nhật thuần miền
     * @param englishInflector bộ biến đổi hình thái tiếng Anh thuần miền
     * @param templates danh sách mẫu câu đã xác thực
     * @param lexicon danh sách mục từ vựng đã xác thực
     * @param blocklist tập các chuỗi câu hoàn chỉnh bị chặn (có thể rỗng)
     */
    public SentenceGenerator(
            Conjugator conjugator,
            EnglishInflector englishInflector,
            List<SentenceTemplate> templates,
            List<LexiconEntry> lexicon,
            Set<String> blocklist
    ) {
        this.conjugator = Objects.requireNonNull(conjugator, "conjugator must not be null");
        this.englishInflector = Objects.requireNonNull(englishInflector, "englishInflector must not be null");
        Objects.requireNonNull(templates, "templates must not be null");
        Objects.requireNonNull(lexicon, "lexicon must not be null");
        Objects.requireNonNull(blocklist, "blocklist must not be null");

        this.templates = List.copyOf(templates);
        this.lexicon = List.copyOf(lexicon);
        this.blocklist = normalizeBlocklist(blocklist);
        this.templatesByGrammarPoint = groupTemplatesByGrammarPoint(this.templates);
    }

    /**
     * Kiểm tra một điểm ngữ pháp có ít nhất một mẫu câu được hỗ trợ hay không.
     *
     * @param grammarPointId mã điểm ngữ pháp cần kiểm tra
     * @return true nếu đã có mẫu câu cho điểm ngữ pháp này
     */
    public boolean hasSupport(String grammarPointId) {
        if (grammarPointId == null || grammarPointId.isBlank()) {
            return false;
        }
        return templatesByGrammarPoint.containsKey(grammarPointId.trim());
    }

    /**
     * Trả về tập hợp bất biến toàn bộ mã điểm ngữ pháp được bộ máy sinh câu này hỗ trợ.
     *
     * @return tập bất biến các mã điểm ngữ pháp có ít nhất một mẫu câu
     */
    public Set<String> supportedGrammarPointIds() {
        return Set.copyOf(templatesByGrammarPoint.keySet());
    }

    /**
     * Tính cấp độ từ vựng thấp nhất mà tại đó có ít nhất một mẫu câu của điểm ngữ pháp
     * thỏa mãn được toàn bộ các ô bắt buộc (bao gồm cặp neo - phụ thuộc khung ngữ nghĩa).
     *
     * @param grammarPointId mã điểm ngữ pháp cần truy vấn
     * @return cấp độ từ vựng tối thiểu nếu tồn tại, hoặc rỗng nếu không hỗ trợ / không thỏa mãn ở mọi cấp độ
     */
    public Optional<ProficiencyLevel> minimumVocabularyLevel(String grammarPointId) {
        if (grammarPointId == null || grammarPointId.isBlank()) {
            return Optional.empty();
        }
        List<SentenceTemplate> grammarTemplates = templatesByGrammarPoint.get(grammarPointId.trim());
        if (grammarTemplates == null || grammarTemplates.isEmpty()) {
            return Optional.empty();
        }

        List<ProficiencyLevel> scaleLevels = ProficiencyLevelOrder.orderedScaleLevels(
                grammarTemplates.getFirst().minVocabLevel()
        );
        for (ProficiencyLevel level : scaleLevels) {
            List<LexiconEntry> filteredPool = filterLexiconAtOrBelow(level);
            for (SentenceTemplate template : grammarTemplates) {
                if (ProficiencyLevelOrder.isAtOrBelow(template.minVocabLevel(), level)
                        && isTemplateSatisfiable(template, filteredPool)) {
                    return Optional.of(level);
                }
            }
        }
        return Optional.empty();
    }

    /**
     * Sinh ngẫu nhiên (hoặc tất định theo nguồn random truyền vào) một câu ví dụ
     * cho điểm ngữ pháp với trần từ vựng chỉ định.
     *
     * @param grammarPointId mã điểm ngữ pháp cần sinh ví dụ
     * @param maxVocabLevel cấp độ từ vựng tối đa được phép sử dụng
     * @param random bộ sinh số ngẫu nhiên (hỗ trợ seed cố định để kiểm thử tất định)
     * @return kết quả sinh câu {@link GenerationResult.Success} hoặc {@link GenerationResult.Unavailable}
     */
    public GenerationResult generate(
            String grammarPointId,
            ProficiencyLevel maxVocabLevel,
            RandomGenerator random
    ) {
        Objects.requireNonNull(maxVocabLevel, "maxVocabLevel must not be null");
        Objects.requireNonNull(random, "random must not be null");

        if (grammarPointId == null || grammarPointId.isBlank()) {
            return new GenerationResult.Unavailable(
                    GenerationResult.UnavailableReason.UNSUPPORTED_GRAMMAR_POINT,
                    null
            );
        }

        List<SentenceTemplate> grammarTemplates = templatesByGrammarPoint.get(grammarPointId.trim());
        if (grammarTemplates == null || grammarTemplates.isEmpty()) {
            return new GenerationResult.Unavailable(
                    GenerationResult.UnavailableReason.UNSUPPORTED_GRAMMAR_POINT,
                    null
            );
        }

        List<LexiconEntry> filteredPool = filterLexiconAtOrBelow(maxVocabLevel);
        List<SentenceTemplate> eligibleTemplates = new ArrayList<>();
        for (SentenceTemplate template : grammarTemplates) {
            if (ProficiencyLevelOrder.isAtOrBelow(template.minVocabLevel(), maxVocabLevel)
                    && isTemplateSatisfiable(template, filteredPool)) {
                eligibleTemplates.add(template);
            }
        }

        if (eligibleTemplates.isEmpty()) {
            ProficiencyLevel lowestLevel = minimumVocabularyLevel(grammarPointId).orElse(null);
            return new GenerationResult.Unavailable(
                    GenerationResult.UnavailableReason.INSUFFICIENT_VOCABULARY,
                    lowestLevel
            );
        }

        // Thử tối đa MAX_GENERATION_ATTEMPTS lần để tránh câu nằm trong danh sách chặn
        for (int attempt = 0; attempt < MAX_GENERATION_ATTEMPTS; attempt++) {
            SentenceTemplate chosenTemplate = eligibleTemplates.get(random.nextInt(eligibleTemplates.size()));
            GeneratedSentence sentence = realizeTemplate(chosenTemplate, filteredPool, random);
            if (!blocklist.contains(sentence.surfaceText())) {
                return new GenerationResult.Success(sentence);
            }
        }

        return new GenerationResult.Unavailable(
                GenerationResult.UnavailableReason.BLOCKLIST_EXHAUSTED,
                null
        );
    }

    private GeneratedSentence realizeTemplate(
            SentenceTemplate template,
            List<LexiconEntry> pool,
            RandomGenerator random
    ) {
        // Thu thập các ô bắt buộc trước để làm nền kiểm tra tính khả thi của nhóm tùy chọn
        List<TemplatePart.SlotPart> requiredSlots = new ArrayList<>();
        collectRequiredSlots(template.parts(), requiredSlots);

        List<TemplatePart> activeFlatParts = new ArrayList<>();
        List<TemplatePart.SlotPart> activeSlots = new ArrayList<>(requiredSlots);
        expandParts(template.parts(), activeFlatParts, activeSlots, pool, random);

        // Phân giải toàn bộ các ô đang hoạt động theo thứ tự: ô neo -> ô phụ thuộc khung -> ô độc lập
        Map<String, LexiconEntry> resolvedSlots = resolveActiveSlots(activeFlatParts, pool, random);

        // Phát sinh danh sách token theo đúng thứ tự xuất hiện trong mẫu câu
        List<SentenceToken> tokens = new ArrayList<>(activeFlatParts.size());
        Map<String, String> realizedSlotSurfaces = new LinkedHashMap<>(resolvedSlots.size());
        for (TemplatePart part : activeFlatParts) {
            if (part instanceof TemplatePart.LiteralPart literal) {
                tokens.add(new SentenceToken(
                        literal.text(),
                        literal.reading(),
                        null,
                        literal.text(),
                        literal.reading(),
                        null,
                        null,
                        null,
                        null,
                        true
                ));
            } else if (part instanceof TemplatePart.FixedTokenPart fixed) {
                tokens.add(fixed.token());
            } else if (part instanceof TemplatePart.SlotPart slot) {
                LexiconEntry entry = resolvedSlots.get(slot.name());
                if (entry == null) {
                    throw new IllegalStateException("Slot was not resolved: " + slot.name());
                }
                if (slot.englishForm() != null) {
                    Set<String> agreementTags = Set.of();
                    if (slot.agreeWithSlot() != null) {
                        LexiconEntry subjectEntry = resolvedSlots.get(slot.agreeWithSlot());
                        if (subjectEntry == null) {
                            throw new IllegalStateException(
                                    "Agreement slot " + slot.agreeWithSlot()
                                            + " was not resolved for slot " + slot.name()
                            );
                        }
                        agreementTags = subjectEntry.tags();
                    }
                    String inflected = englishInflector.inflect(
                            entry.surface(),
                            slot.englishForm(),
                            entry.tags(),
                            agreementTags
                    );
                    realizedSlotSurfaces.put(slot.name(), inflected);
                    tokens.add(new SentenceToken(
                            inflected,
                            inflected,
                            entry.entryKey(),
                            entry.surface(),
                            entry.reading(),
                            entry.pos(),
                            entry.level(),
                            entry.glossVi(),
                            entry.glossEn(),
                            false
                    ));
                } else if (!slot.conjugationChain().isEmpty()) {
                    ConjugationResult conjugated = conjugator.conjugateChained(
                            new ConjugationTarget(entry.surface(), entry.reading(), entry.wordClass()),
                            slot.conjugationChain()
                    );
                    realizedSlotSurfaces.put(slot.name(), conjugated.surface());
                    tokens.add(new SentenceToken(
                            conjugated.surface(),
                            conjugated.reading(),
                            entry.entryKey(),
                            entry.surface(),
                            entry.reading(),
                            entry.pos(),
                            entry.level(),
                            entry.glossVi(),
                            entry.glossEn(),
                            false
                    ));
                } else {
                    realizedSlotSurfaces.put(slot.name(), entry.surface());
                    tokens.add(new SentenceToken(
                            entry.surface(),
                            entry.reading(),
                            entry.entryKey(),
                            entry.surface(),
                            entry.reading(),
                            entry.pos(),
                            entry.level(),
                            entry.glossVi(),
                            entry.glossEn(),
                            false
                    ));
                }
            }
        }

        boolean isEnglishTemplate = !template.minVocabLevel().isJlpt();
        if (isEnglishTemplate && !tokens.isEmpty()) {
            SentenceToken first = tokens.getFirst();
            String capitalizedSurface = EnglishInflector.capitalizeSentence(first.surface());
            String capitalizedReading = EnglishInflector.capitalizeSentence(first.reading());
            if (!capitalizedSurface.equals(first.surface()) || !capitalizedReading.equals(first.reading())) {
                tokens.set(0, new SentenceToken(
                        capitalizedSurface,
                        capitalizedReading,
                        first.entryKey(),
                        first.baseForm(),
                        first.baseReading(),
                        first.partOfSpeech(),
                        first.level(),
                        first.glossVi(),
                        first.glossEn(),
                        first.literal()
                ));
            }
        }

        String translationVi = renderTranslation(template.translationVi(), resolvedSlots, realizedSlotSurfaces, true, isEnglishTemplate);
        String translationEn = renderTranslation(template.translationEn(), resolvedSlots, realizedSlotSurfaces, false, isEnglishTemplate);

        return new GeneratedSentence(
                template.grammarPointId(),
                template.id(),
                tokens,
                translationVi,
                translationEn
        );
    }

    private void expandParts(
            List<TemplatePart> parts,
            List<TemplatePart> activeFlatParts,
            List<TemplatePart.SlotPart> currentActiveSlots,
            List<LexiconEntry> pool,
            RandomGenerator random
    ) {
        for (TemplatePart part : parts) {
            if (part instanceof TemplatePart.LiteralPart
                    || part instanceof TemplatePart.SlotPart
                    || part instanceof TemplatePart.FixedTokenPart) {
                activeFlatParts.add(part);
            } else if (part instanceof TemplatePart.OptionalGroupPart group) {
                if (random.nextDouble() >= group.probability()) {
                    continue;
                }
                // Chỉ bật nhóm tùy chọn nếu toàn bộ các ô con trong nhóm cùng thỏa mãn đồng thời với kho từ hiện có
                List<TemplatePart.SlotPart> groupRequiredSlots = new ArrayList<>();
                collectRequiredSlots(group.parts(), groupRequiredSlots);

                List<TemplatePart.SlotPart> candidateSlots = new ArrayList<>(currentActiveSlots.size() + groupRequiredSlots.size());
                candidateSlots.addAll(currentActiveSlots);
                candidateSlots.addAll(groupRequiredSlots);

                if (areSlotsSatisfiable(candidateSlots, pool)) {
                    currentActiveSlots.addAll(groupRequiredSlots);
                    expandParts(group.parts(), activeFlatParts, currentActiveSlots, pool, random);
                }
            }
        }
    }

    private Map<String, LexiconEntry> resolveActiveSlots(
            List<TemplatePart> activeFlatParts,
            List<LexiconEntry> pool,
            RandomGenerator random
    ) {
        List<TemplatePart.SlotPart> slots = new ArrayList<>();
        for (TemplatePart part : activeFlatParts) {
            if (part instanceof TemplatePart.SlotPart slot) {
                slots.add(slot);
            }
        }

        Map<String, List<TemplatePart.SlotPart>> dependentsByAnchor = new LinkedHashMap<>();
        for (TemplatePart.SlotPart slot : slots) {
            if (slot.isFrameDependent()) {
                dependentsByAnchor
                        .computeIfAbsent(slot.fromFrameOf(), ignored -> new ArrayList<>())
                        .add(slot);
            }
        }

        Map<String, LexiconEntry> resolved = new LinkedHashMap<>();

        // Bước 1: chọn các ô neo trước, chỉ giữ các mục từ có ứng viên hợp lệ cho mọi ô phụ thuộc khung
        for (TemplatePart.SlotPart slot : slots) {
            List<TemplatePart.SlotPart> dependents = dependentsByAnchor.get(slot.name());
            if (dependents == null || dependents.isEmpty()) {
                continue;
            }
            List<LexiconEntry> validAnchors = findValidAnchorCandidates(slot, dependents, pool);
            if (validAnchors.isEmpty()) {
                throw new IllegalStateException("No valid anchor candidates for slot: " + slot.name());
            }
            resolved.put(slot.name(), validAnchors.get(random.nextInt(validAnchors.size())));
        }

        // Bước 2: chọn các ô phụ thuộc dựa trên khung ngữ nghĩa của ô neo đã chọn
        for (TemplatePart.SlotPart slot : slots) {
            if (!slot.isFrameDependent()) {
                continue;
            }
            LexiconEntry anchor = resolved.get(slot.fromFrameOf());
            if (anchor == null) {
                throw new IllegalStateException(
                        "Anchor slot " + slot.fromFrameOf() + " was not resolved before dependent slot " + slot.name()
                );
            }
            List<LexiconEntry> validDependents = findMatchingDependentCandidates(slot, anchor, pool);
            if (validDependents.isEmpty()) {
                throw new IllegalStateException(
                        "No valid dependent candidates for slot " + slot.name() + " from anchor " + anchor.id()
                );
            }
            resolved.put(slot.name(), validDependents.get(random.nextInt(validDependents.size())));
        }

        // Bước 3: chọn các ô độc lập còn lại
        for (TemplatePart.SlotPart slot : slots) {
            if (resolved.containsKey(slot.name())) {
                continue;
            }
            List<LexiconEntry> candidates = findBaseMatchingCandidates(slot, pool);
            if (candidates.isEmpty()) {
                throw new IllegalStateException("No valid candidates for slot: " + slot.name());
            }
            resolved.put(slot.name(), candidates.get(random.nextInt(candidates.size())));
        }

        return resolved;
    }

    private boolean isTemplateSatisfiable(SentenceTemplate template, List<LexiconEntry> pool) {
        List<TemplatePart.SlotPart> requiredSlots = new ArrayList<>();
        collectRequiredSlots(template.parts(), requiredSlots);
        return areSlotsSatisfiable(requiredSlots, pool);
    }

    private boolean areSlotsSatisfiable(List<TemplatePart.SlotPart> slots, List<LexiconEntry> pool) {
        if (slots.isEmpty()) {
            return true;
        }
        Map<String, TemplatePart.SlotPart> slotsByName = new LinkedHashMap<>();
        Map<String, List<TemplatePart.SlotPart>> dependentsByAnchor = new LinkedHashMap<>();
        for (TemplatePart.SlotPart slot : slots) {
            slotsByName.put(slot.name(), slot);
            if (slot.isFrameDependent()) {
                dependentsByAnchor
                        .computeIfAbsent(slot.fromFrameOf(), ignored -> new ArrayList<>())
                        .add(slot);
            }
        }

        // Mỗi ô phụ thuộc khung hoặc hòa hợp chủ ngữ phải có ô neo hiện diện trong cùng tập ô đang xét
        for (TemplatePart.SlotPart slot : slots) {
            if (slot.agreeWithSlot() != null && !slotsByName.containsKey(slot.agreeWithSlot())) {
                return false;
            }
        }
        for (String anchorName : dependentsByAnchor.keySet()) {
            TemplatePart.SlotPart anchorSlot = slotsByName.get(anchorName);
            if (anchorSlot == null) {
                return false;
            }
            if (findValidAnchorCandidates(anchorSlot, dependentsByAnchor.get(anchorName), pool).isEmpty()) {
                return false;
            }
        }

        // Mỗi ô độc lập phải có ít nhất một ứng viên phù hợp
        for (TemplatePart.SlotPart slot : slots) {
            if (slot.isFrameDependent() || dependentsByAnchor.containsKey(slot.name())) {
                continue;
            }
            if (findBaseMatchingCandidates(slot, pool).isEmpty()) {
                return false;
            }
        }

        return true;
    }

    private List<LexiconEntry> findValidAnchorCandidates(
            TemplatePart.SlotPart anchorSlot,
            List<TemplatePart.SlotPart> dependentSlots,
            List<LexiconEntry> pool
    ) {
        List<LexiconEntry> baseCandidates = findBaseMatchingCandidates(anchorSlot, pool);
        List<LexiconEntry> validAnchors = new ArrayList<>();
        for (LexiconEntry candidate : baseCandidates) {
            boolean satisfiesAllDependents = true;
            for (TemplatePart.SlotPart dependent : dependentSlots) {
                if (findMatchingDependentCandidates(dependent, candidate, pool).isEmpty()) {
                    satisfiesAllDependents = false;
                    break;
                }
            }
            if (satisfiesAllDependents) {
                validAnchors.add(candidate);
            }
        }
        return validAnchors;
    }

    private List<LexiconEntry> findMatchingDependentCandidates(
            TemplatePart.SlotPart dependentSlot,
            LexiconEntry anchor,
            List<LexiconEntry> pool
    ) {
        Set<String> allowedFrameTags = anchor.frames().get(dependentSlot.frameRole());
        if (allowedFrameTags == null || allowedFrameTags.isEmpty()) {
            return List.of();
        }
        List<LexiconEntry> matches = new ArrayList<>();
        for (LexiconEntry entry : pool) {
            if (matchesBaseSlot(entry, dependentSlot)
                    && !Collections.disjoint(entry.tags(), allowedFrameTags)) {
                matches.add(entry);
            }
        }
        return matches;
    }

    private List<LexiconEntry> findBaseMatchingCandidates(TemplatePart.SlotPart slot, List<LexiconEntry> pool) {
        List<LexiconEntry> matches = new ArrayList<>();
        for (LexiconEntry entry : pool) {
            if (matchesBaseSlot(entry, slot)) {
                matches.add(entry);
            }
        }
        return matches;
    }

    private boolean matchesBaseSlot(LexiconEntry entry, TemplatePart.SlotPart slot) {
        if (!entry.pos().equals(slot.pos())) {
            return false;
        }
        if (!entry.tags().containsAll(slot.requiredTags())) {
            return false;
        }
        if (slot.requiresFrameRole() != null) {
            Set<String> roleTags = entry.frames().get(slot.requiresFrameRole());
            if (roleTags == null || roleTags.isEmpty()) {
                return false;
            }
        }
        if (!slot.conjugationChain().isEmpty()) {
            return entry.wordClass() != null
                    && isConjugationChainSupported(entry.wordClass(), slot.conjugationChain());
        }
        return true;
    }

    private static boolean isConjugationChainSupported(WordClass initialClass, List<ConjugationForm> chain) {
        WordClass currentClass = initialClass;
        for (int i = 0; i < chain.size(); i++) {
            ConjugationForm form = chain.get(i);
            if (!form.isSupportedFor(currentClass)) {
                return false;
            }
            if (i + 1 < chain.size()) {
                WordClass derivedClass = deriveChainedWordClassOrNull(currentClass, form);
                if (derivedClass == null) {
                    return false;
                }
                currentClass = derivedClass;
            }
        }
        return true;
    }

    private static WordClass deriveChainedWordClassOrNull(WordClass currentClass, ConjugationForm previousForm) {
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
        return null;
    }

    private List<LexiconEntry> filterLexiconAtOrBelow(ProficiencyLevel maxVocabLevel) {
        List<LexiconEntry> filtered = new ArrayList<>();
        for (LexiconEntry entry : lexicon) {
            if (ProficiencyLevelOrder.isAtOrBelow(entry.level(), maxVocabLevel)) {
                filtered.add(entry);
            }
        }
        return filtered;
    }

    private static void collectRequiredSlots(
            List<TemplatePart> parts,
            List<TemplatePart.SlotPart> sink
    ) {
        for (TemplatePart part : parts) {
            if (part instanceof TemplatePart.SlotPart slot) {
                sink.add(slot);
            }
        }
    }

    private static String renderTranslation(
            String templateTranslation,
            Map<String, LexiconEntry> resolvedSlots,
            Map<String, String> realizedSlotSurfaces,
            boolean vietnamese,
            boolean isEnglishTemplate
    ) {
        if (templateTranslation == null) {
            return null;
        }
        Matcher matcher = PLACEHOLDER_PATTERN.matcher(templateTranslation);
        StringBuilder output = new StringBuilder();
        while (matcher.find()) {
            String slotName = matcher.group(1);
            String fallbackValue = matcher.group(2);
            LexiconEntry resolved = resolvedSlots.get(slotName);

            String replacement;
            if (resolved != null) {
                if (!vietnamese && isEnglishTemplate) {
                    String realized = realizedSlotSurfaces.get(slotName);
                    replacement = realized != null ? realized : resolved.surface();
                } else {
                    String gloss = vietnamese ? resolved.glossVi() : resolved.glossEn();
                    if (gloss != null) {
                        replacement = gloss;
                    } else if (fallbackValue != null) {
                        replacement = fallbackValue;
                    } else {
                        replacement = resolved.surface();
                    }
                }
            } else {
                replacement = fallbackValue != null ? fallbackValue : "";
            }
            matcher.appendReplacement(output, Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(output);

        String cleaned = output.toString().replaceAll("\\s{2,}", " ").trim();
        if (cleaned.indexOf('{') >= 0 || cleaned.indexOf('}') >= 0) {
            throw new IllegalStateException("Unresolved placeholder found in rendered translation: " + cleaned);
        }
        return capitalizeFirstLetter(cleaned);
    }

    private static String capitalizeFirstLetter(String text) {
        if (text.isEmpty()) {
            return text;
        }
        int firstCodePoint = text.codePointAt(0);
        int upperCodePoint = Character.toUpperCase(firstCodePoint);
        if (firstCodePoint == upperCodePoint) {
            return text;
        }
        StringBuilder builder = new StringBuilder(text.length());
        builder.appendCodePoint(upperCodePoint);
        builder.append(text, Character.charCount(firstCodePoint), text.length());
        return builder.toString();
    }

    private static Set<String> normalizeBlocklist(Set<String> rawBlocklist) {
        if (rawBlocklist.isEmpty()) {
            return Set.of();
        }
        Set<String> normalized = new LinkedHashSet<>(rawBlocklist.size());
        for (String blocked : rawBlocklist) {
            if (blocked != null && !blocked.isBlank()) {
                normalized.add(blocked.trim());
            }
        }
        return Set.copyOf(normalized);
    }

    private static Map<String, List<SentenceTemplate>> groupTemplatesByGrammarPoint(
            List<SentenceTemplate> templates
    ) {
        Map<String, List<SentenceTemplate>> grouped = new LinkedHashMap<>();
        for (SentenceTemplate template : templates) {
            grouped.computeIfAbsent(template.grammarPointId(), ignored -> new ArrayList<>())
                    .add(template);
        }
        Map<String, List<SentenceTemplate>> immutable = new LinkedHashMap<>(grouped.size());
        for (Map.Entry<String, List<SentenceTemplate>> entry : grouped.entrySet()) {
            immutable.put(entry.getKey(), List.copyOf(entry.getValue()));
        }
        return Collections.unmodifiableMap(immutable);
    }
}
