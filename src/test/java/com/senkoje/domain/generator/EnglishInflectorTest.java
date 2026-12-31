package com.senkoje.domain.generator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.senkoje.domain.conjugation.Conjugator;
import com.senkoje.domain.model.ProficiencyLevel;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;
import org.junit.jupiter.api.Test;

/**
 * Kiểm thử đơn vị toàn diện cho {@link EnglishInflector}, {@link EnglishInflectionForm}
 * và tích hợp chia hình thái tiếng Anh trong {@link SentenceGenerator}.
 */
class EnglishInflectorTest {

    private final EnglishInflector inflector = new EnglishInflector();

    @Test
    void pluralizesRegularEsIesIrregularsAndPreservesUncountables() {
        // Quy tắc thường và nguyên âm + y
        assertEquals("books", inflector.pluralize("book", Set.of()));
        assertEquals("days", inflector.pluralize("day", Set.of()));
        assertEquals("keys", inflector.pluralize("key", Set.of()));

        // Tận cùng -s, -sh, -ch, -x, -z và phụ âm + y
        assertEquals("buses", inflector.pluralize("bus", Set.of()));
        assertEquals("boxes", inflector.pluralize("box", Set.of()));
        assertEquals("classes", inflector.pluralize("class", Set.of()));
        assertEquals("watches", inflector.pluralize("watch", Set.of()));
        assertEquals("dishes", inflector.pluralize("dish", Set.of()));
        assertEquals("cities", inflector.pluralize("city", Set.of()));
        assertEquals("families", inflector.pluralize("family", Set.of()));
        assertEquals("libraries", inflector.pluralize("library", Set.of()));

        // Bất quy tắc tuyển chọn
        assertEquals("children", inflector.pluralize("child", Set.of()));
        assertEquals("people", inflector.pluralize("person", Set.of()));
        assertEquals("men", inflector.pluralize("man", Set.of()));
        assertEquals("women", inflector.pluralize("woman", Set.of()));
        assertEquals("feet", inflector.pluralize("foot", Set.of()));
        assertEquals("teeth", inflector.pluralize("tooth", Set.of()));
        assertEquals("mice", inflector.pluralize("mouse", Set.of()));
        assertEquals("fish", inflector.pluralize("fish", Set.of()));
        assertEquals("sheep", inflector.pluralize("sheep", Set.of()));
        assertEquals("deer", inflector.pluralize("deer", Set.of()));
        assertEquals("knives", inflector.pluralize("knife", Set.of()));
        assertEquals("lives", inflector.pluralize("life", Set.of()));
        assertEquals("leaves", inflector.pluralize("leaf", Set.of()));
        assertEquals("wives", inflector.pluralize("wife", Set.of()));
        assertEquals("shelves", inflector.pluralize("shelf", Set.of()));
        assertEquals("potatoes", inflector.pluralize("potato", Set.of()));
        assertEquals("tomatoes", inflector.pluralize("tomato", Set.of()));

        // Danh từ không đếm được giữ nguyên
        assertEquals("water", inflector.pluralize("water", Set.of("uncountable")));
        assertEquals("coffee", inflector.pluralize("coffee", Set.of("uncountable")));
        assertEquals("advice", inflector.pluralize("advice", Set.of("uncountable")));
        assertEquals("rice", inflector.pluralize("rice", Set.of("uncountable")));
    }

    @Test
    void formsThirdPersonSingularCorrectly() {
        assertEquals("is", inflector.thirdPersonSingular("be"));
        assertEquals("has", inflector.thirdPersonSingular("have"));
        assertEquals("does", inflector.thirdPersonSingular("do"));
        assertEquals("goes", inflector.thirdPersonSingular("go"));

        assertEquals("studies", inflector.thirdPersonSingular("study"));
        assertEquals("tries", inflector.thirdPersonSingular("try"));
        assertEquals("plays", inflector.thirdPersonSingular("play"));
        assertEquals("enjoys", inflector.thirdPersonSingular("enjoy"));

        assertEquals("watches", inflector.thirdPersonSingular("watch"));
        assertEquals("washes", inflector.thirdPersonSingular("wash"));
        assertEquals("fixes", inflector.thirdPersonSingular("fix"));
        assertEquals("passes", inflector.thirdPersonSingular("pass"));
        assertEquals("buzzes", inflector.thirdPersonSingular("buzz"));

        assertEquals("drinks", inflector.thirdPersonSingular("drink"));
        assertEquals("reads", inflector.thirdPersonSingular("read"));
    }

    @Test
    void formsPresentParticipleWithCvcDoublingSilentEAndNoOverDoubling() {
        // Bất quy tắc và -ie -> -ying
        assertEquals("being", inflector.presentParticiple("be"));
        assertEquals("dying", inflector.presentParticiple("die"));
        assertEquals("lying", inflector.presentParticiple("lie"));
        assertEquals("tying", inflector.presentParticiple("tie"));

        // Gấp đôi phụ âm cuối theo tập chuẩn CVC
        assertEquals("running", inflector.presentParticiple("run"));
        assertEquals("sitting", inflector.presentParticiple("sit"));
        assertEquals("swimming", inflector.presentParticiple("swim"));
        assertEquals("getting", inflector.presentParticiple("get"));
        assertEquals("stopping", inflector.presentParticiple("stop"));
        assertEquals("planning", inflector.presentParticiple("plan"));
        assertEquals("shopping", inflector.presentParticiple("shop"));
        assertEquals("beginning", inflector.presentParticiple("begin"));
        assertEquals("putting", inflector.presentParticiple("put"));
        assertEquals("cutting", inflector.presentParticiple("cut"));
        assertEquals("chatting", inflector.presentParticiple("chat"));
        assertEquals("dropping", inflector.presentParticiple("drop"));
        assertEquals("preferring", inflector.presentParticiple("prefer"));
        assertEquals("forgetting", inflector.presentParticiple("forget"));
        assertEquals("winning", inflector.presentParticiple("win"));
        assertEquals("jogging", inflector.presentParticiple("jog"));
        assertEquals("clapping", inflector.presentParticiple("clap"));
        assertEquals("fitting", inflector.presentParticiple("fit"));

        // Tuyệt đối không gấp đôi các động từ không nhấn âm cuối (chuẩn Mỹ)
        assertEquals("traveling", inflector.presentParticiple("travel"));
        assertEquals("opening", inflector.presentParticiple("open"));
        assertEquals("listening", inflector.presentParticiple("listen"));
        assertEquals("visiting", inflector.presentParticiple("visit"));
        assertEquals("happening", inflector.presentParticiple("happen"));
        assertEquals("entering", inflector.presentParticiple("enter"));
        assertEquals("offering", inflector.presentParticiple("offer"));
        assertEquals("developing", inflector.presentParticiple("develop"));
        assertEquals("remembering", inflector.presentParticiple("remember"));
        assertEquals("answering", inflector.presentParticiple("answer"));

        // Bỏ -e câm nhưng giữ -ee, -ye, -oe
        assertEquals("writing", inflector.presentParticiple("write"));
        assertEquals("making", inflector.presentParticiple("make"));
        assertEquals("living", inflector.presentParticiple("live"));
        assertEquals("seeing", inflector.presentParticiple("see"));
        assertEquals("agreeing", inflector.presentParticiple("agree"));
        assertEquals("dyeing", inflector.presentParticiple("dye"));
        assertEquals("hoeing", inflector.presentParticiple("hoe"));
    }

    @Test
    void formsPastSimpleAndPastParticipleForIrregularAndRegularVerbs() {
        // Động từ bất quy tắc phổ biến A1-B2
        assertEquals("was", inflector.pastSimple("be"));
        assertEquals("been", inflector.pastParticiple("be"));
        assertEquals("went", inflector.pastSimple("go"));
        assertEquals("gone", inflector.pastParticiple("go"));
        assertEquals("ate", inflector.pastSimple("eat"));
        assertEquals("eaten", inflector.pastParticiple("eat"));
        assertEquals("bought", inflector.pastSimple("buy"));
        assertEquals("bought", inflector.pastParticiple("buy"));
        assertEquals("saw", inflector.pastSimple("see"));
        assertEquals("seen", inflector.pastParticiple("see"));
        assertEquals("wrote", inflector.pastSimple("write"));
        assertEquals("written", inflector.pastParticiple("write"));
        assertEquals("read", inflector.pastSimple("read"));
        assertEquals("read", inflector.pastParticiple("read"));
        assertEquals("drank", inflector.pastSimple("drink"));
        assertEquals("drunk", inflector.pastParticiple("drink"));
        assertEquals("swam", inflector.pastSimple("swim"));
        assertEquals("swum", inflector.pastParticiple("swim"));
        assertEquals("spoke", inflector.pastSimple("speak"));
        assertEquals("spoken", inflector.pastParticiple("speak"));
        assertEquals("chose", inflector.pastSimple("choose"));
        assertEquals("chosen", inflector.pastParticiple("choose"));
        assertEquals("taught", inflector.pastSimple("teach"));
        assertEquals("taught", inflector.pastParticiple("teach"));
        assertEquals("flew", inflector.pastSimple("fly"));
        assertEquals("flown", inflector.pastParticiple("fly"));
        assertEquals("forgot", inflector.pastSimple("forget"));
        assertEquals("forgotten", inflector.pastParticiple("forget"));
        assertEquals("understood", inflector.pastSimple("understand"));
        assertEquals("understood", inflector.pastParticiple("understand"));
        assertEquals("put", inflector.pastSimple("put"));
        assertEquals("put", inflector.pastParticiple("put"));

        // Quy tắc thêm -ed, -d, -ied và gấp đôi CVC
        assertEquals("worked", inflector.pastSimple("work"));
        assertEquals("worked", inflector.pastParticiple("work"));
        assertEquals("lived", inflector.pastSimple("live"));
        assertEquals("decided", inflector.pastParticiple("decide"));
        assertEquals("studied", inflector.pastSimple("study"));
        assertEquals("studied", inflector.pastParticiple("study"));
        assertEquals("played", inflector.pastSimple("play"));
        assertEquals("stopped", inflector.pastSimple("stop"));
        assertEquals("planned", inflector.pastSimple("plan"));
        assertEquals("shopped", inflector.pastSimple("shop"));
        assertEquals("dropped", inflector.pastSimple("drop"));
        assertEquals("preferred", inflector.pastSimple("prefer"));
        assertEquals("chatted", inflector.pastSimple("chat"));
        assertEquals("jogged", inflector.pastSimple("jog"));
        assertEquals("clapped", inflector.pastSimple("clap"));
        assertEquals("traveled", inflector.pastSimple("travel"));
        assertEquals("opened", inflector.pastSimple("open"));
        assertEquals("listened", inflector.pastSimple("listen"));
        assertEquals("visited", inflector.pastSimple("visit"));
    }

    @Test
    void formsComparativesAndSuperlativesForIrregularShortAndMultiSyllableAdjectives() {
        assertEquals("better", inflector.comparative("good"));
        assertEquals("best", inflector.superlative("good"));
        assertEquals("worse", inflector.comparative("bad"));
        assertEquals("worst", inflector.superlative("bad"));
        assertEquals("farther", inflector.comparative("far"));
        assertEquals("farthest", inflector.superlative("far"));
        assertEquals("less", inflector.comparative("little"));
        assertEquals("least", inflector.superlative("little"));
        assertEquals("more", inflector.comparative("many"));
        assertEquals("most", inflector.superlative("many"));

        assertEquals("bigger", inflector.comparative("big"));
        assertEquals("biggest", inflector.superlative("big"));
        assertEquals("hotter", inflector.comparative("hot"));
        assertEquals("hottest", inflector.superlative("hot"));
        assertEquals("happier", inflector.comparative("happy"));
        assertEquals("happiest", inflector.superlative("happy"));
        assertEquals("busier", inflector.comparative("busy"));
        assertEquals("busiest", inflector.superlative("busy"));
        assertEquals("easier", inflector.comparative("easy"));
        assertEquals("easiest", inflector.superlative("easy"));
        assertEquals("friendlier", inflector.comparative("friendly"));
        assertEquals("friendliest", inflector.superlative("friendly"));
        assertEquals("nicer", inflector.comparative("nice"));
        assertEquals("nicest", inflector.superlative("nice"));
        assertEquals("taller", inflector.comparative("tall"));
        assertEquals("tallest", inflector.superlative("tall"));
        assertEquals("quieter", inflector.comparative("quiet"));
        assertEquals("quietest", inflector.superlative("quiet"));

        assertEquals("more interesting", inflector.comparative("interesting"));
        assertEquals("most interesting", inflector.superlative("interesting"));
        assertEquals("more comfortable", inflector.comparative("comfortable"));
        assertEquals("most comfortable", inflector.superlative("comfortable"));
    }

    @Test
    void selectsPhoneticIndefiniteArticlesWithExceptionsAndUncountableBypass() {
        assertEquals("an hour", inflector.withIndefiniteArticle("hour", Set.of()));
        assertEquals("an honest", inflector.withIndefiniteArticle("honest", Set.of()));
        assertEquals("an honor", inflector.withIndefiniteArticle("honor", Set.of()));
        assertEquals("an heir", inflector.withIndefiniteArticle("heir", Set.of()));
        assertEquals("an herb", inflector.withIndefiniteArticle("herb", Set.of()));
        assertEquals("an MBA", inflector.withIndefiniteArticle("MBA", Set.of()));
        assertEquals("an MP3", inflector.withIndefiniteArticle("MP3", Set.of()));
        assertEquals("an x-ray", inflector.withIndefiniteArticle("x-ray", Set.of()));

        assertEquals("a university", inflector.withIndefiniteArticle("university", Set.of()));
        assertEquals("a uniform", inflector.withIndefiniteArticle("uniform", Set.of()));
        assertEquals("a unique", inflector.withIndefiniteArticle("unique", Set.of()));
        assertEquals("a useful", inflector.withIndefiniteArticle("useful", Set.of()));
        assertEquals("a user", inflector.withIndefiniteArticle("user", Set.of()));
        assertEquals("a European", inflector.withIndefiniteArticle("European", Set.of()));
        assertEquals("a one-way", inflector.withIndefiniteArticle("one-way", Set.of()));
        assertEquals("a ukulele", inflector.withIndefiniteArticle("ukulele", Set.of()));

        assertEquals("an umbrella", inflector.withIndefiniteArticle("umbrella", Set.of()));
        assertEquals("an apple", inflector.withIndefiniteArticle("apple", Set.of()));
        assertEquals("an orange", inflector.withIndefiniteArticle("orange", Set.of()));
        assertEquals("a book", inflector.withIndefiniteArticle("book", Set.of()));
        assertEquals("a student", inflector.withIndefiniteArticle("student", Set.of()));

        // Danh từ không đếm được giữ nguyên không thêm a/an
        assertEquals("water", inflector.withIndefiniteArticle("water", Set.of("uncountable")));
        assertEquals("coffee", inflector.withIndefiniteArticle("coffee", Set.of("uncountable")));
    }

    @Test
    void agreesPresentAndPastBeAcrossSubjectPersonAndNumberTags() {
        Set<String> firstSg = Set.of("first_person_singular");
        Set<String> second = Set.of("second_person");
        Set<String> thirdSg = Set.of("third_person_singular");
        Set<String> plural = Set.of("plural_subject");

        assertEquals("am", inflector.agreePresent("be", firstSg));
        assertEquals("are", inflector.agreePresent("be", second));
        assertEquals("is", inflector.agreePresent("be", thirdSg));
        assertEquals("are", inflector.agreePresent("be", plural));

        assertEquals("do", inflector.agreePresent("do", firstSg));
        assertEquals("does", inflector.agreePresent("do", thirdSg));
        assertEquals("do", inflector.agreePresent("do", plural));

        assertEquals("have", inflector.agreePresent("have", firstSg));
        assertEquals("has", inflector.agreePresent("have", thirdSg));
        assertEquals("have", inflector.agreePresent("have", plural));

        assertEquals("study", inflector.agreePresent("study", firstSg));
        assertEquals("studies", inflector.agreePresent("study", thirdSg));
        assertEquals("study", inflector.agreePresent("study", plural));

        assertEquals("was", inflector.agreeBePast(firstSg));
        assertEquals("were", inflector.agreeBePast(second));
        assertEquals("was", inflector.agreeBePast(thirdSg));
        assertEquals("were", inflector.agreeBePast(plural));
    }

    @Test
    void dispatchesAllInflectionFormsCapitalizesSentenceAndIntegratesWithSentenceGenerator() {
        assertEquals("book", inflector.inflect("book", EnglishInflectionForm.BASE, Set.of(), Set.of()));
        assertEquals("books", inflector.inflect("book", EnglishInflectionForm.PLURAL, Set.of(), Set.of()));
        assertEquals("studies", inflector.inflect("study", EnglishInflectionForm.THIRD_PERSON_SINGULAR, Set.of(), Set.of()));
        assertEquals("swimming", inflector.inflect("swim", EnglishInflectionForm.PRESENT_PARTICIPLE, Set.of(), Set.of()));
        assertEquals("went", inflector.inflect("go", EnglishInflectionForm.PAST_SIMPLE, Set.of(), Set.of()));
        assertEquals("gone", inflector.inflect("go", EnglishInflectionForm.PAST_PARTICIPLE, Set.of(), Set.of()));
        assertEquals("is", inflector.inflect("be", EnglishInflectionForm.PRESENT_AGREE, Set.of(), Set.of("third_person_singular")));
        assertEquals("were", inflector.inflect("be", EnglishInflectionForm.PAST_BE_AGREE, Set.of(), Set.of("plural_subject")));
        assertEquals("an umbrella", inflector.inflect("umbrella", EnglishInflectionForm.ARTICLE_INDEFINITE, Set.of(), Set.of()));
        assertEquals("happier", inflector.inflect("happy", EnglishInflectionForm.COMPARATIVE, Set.of(), Set.of()));
        assertEquals("happiest", inflector.inflect("happy", EnglishInflectionForm.SUPERLATIVE, Set.of(), Set.of()));

        assertEquals("He drinks coffee.", EnglishInflector.capitalizeSentence("he drinks coffee."));
        assertEquals("I am a student.", EnglishInflector.capitalizeSentence("I am a student."));
        assertEquals("A student reads.", EnglishInflector.capitalizeSentence("a student reads."));

        // Ràng buộc khởi tạo SlotPart: không tự hòa hợp và bắt buộc có agreeWithSlot với PRESENT_AGREE / PAST_BE_AGREE
        assertThrows(IllegalArgumentException.class, () -> new TemplatePart.SlotPart(
                "VERB", "verb", Set.of(), null, null, null, null, List.of(),
                EnglishInflectionForm.PRESENT_AGREE, null
        ));
        assertThrows(IllegalArgumentException.class, () -> new TemplatePart.SlotPart(
                "VERB", "verb", Set.of(), null, null, null, null, List.of(),
                EnglishInflectionForm.PRESENT_AGREE, "VERB"
        ));

        // Tích hợp sinh câu tiếng Anh hoàn chỉnh tự động viết hoa đầu câu và hòa hợp động từ
        List<LexiconEntry> lexicon = List.of(
                new LexiconEntry("en_she", null, "she", "she", ProficiencyLevel.CEFR_A1, "pronoun", null,
                        Set.of("subj", "third_person_singular"), Map.of(), "cô ấy", "she"),
                new LexiconEntry("en_study", "en:study", "study", "study", ProficiencyLevel.CEFR_A1, "verb", null,
                        Set.of("action"), Map.of(), "học", "study"),
                new LexiconEntry("en_hour", null, "hour", "hour", ProficiencyLevel.CEFR_A1, "noun", null,
                        Set.of("dur"), Map.of(), "giờ", "hour")
        );
        SentenceTemplate template = new SentenceTemplate(
                "en_test_agree",
                "en_a1_present_simple",
                ProficiencyLevel.CEFR_A1,
                List.of(
                        new TemplatePart.SlotPart("SUBJ", "pronoun", Set.of("subj"), null, null, null, null),
                        new TemplatePart.LiteralPart(" "),
                        new TemplatePart.SlotPart("VERB", "verb", Set.of("action"), null, null, null, null, List.of(),
                                EnglishInflectionForm.PRESENT_AGREE, "SUBJ"),
                        new TemplatePart.LiteralPart(" for "),
                        new TemplatePart.SlotPart("DUR", "noun", Set.of("dur"), null, null, null, null, List.of(),
                                EnglishInflectionForm.ARTICLE_INDEFINITE, null),
                        new TemplatePart.LiteralPart(".")
                ),
                "{SUBJ} {VERB} trong một {DUR}.",
                "{SUBJ} {VERB} for {DUR}."
        );
        SentenceGenerator generator = new SentenceGenerator(new Conjugator(), inflector, List.of(template), lexicon, Set.of());
        GeneratedSentence sentence = assertInstanceOf(
                GenerationResult.Success.class,
                generator.generate("en_a1_present_simple", ProficiencyLevel.CEFR_A1, new SplittableRandom(1L))
        ).sentence();

        assertEquals("She studies for an hour.", sentence.surfaceText());
        assertEquals("Cô ấy học trong một giờ.", sentence.translationVi());
        assertEquals("She studies for an hour.", sentence.translationEn());
    }
}
