package egain.oassdk.generators.java;

import egain.oassdk.OASSDK;
import egain.oassdk.config.GeneratorConfig;
import egain.oassdk.core.exceptions.OASSDKException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code oneOf} with a {@code discriminator} (portalmgr v4 CreateKBEvent) must accept every branch's discriminator
 * value and apply each branch's required / {@code additionalProperties: false} rules only for that branch.
 */
@DisplayName("JerseyModelGenerator oneOf + discriminator")
class JerseyModelGeneratorDiscriminatorOneOfTest {

    @TempDir
    Path tempOutputDir;

    private static final String KB_EVENT_SPEC = "src/test/resources/kb_event_discriminator_oneof.yaml";
    private static final String EDGE_CASES_SPEC = "src/test/resources/discriminator_oneof_edge_cases.yaml";

    private String generate(String modelFileName) throws OASSDKException, IOException {
        return generate(KB_EVENT_SPEC, true, modelFileName);
    }

    private String generate(String specPath, boolean modelsOnly, String modelFileName) throws OASSDKException, IOException {
        Path outputDir = tempOutputDir.resolve(modelsOnly ? "models" : "app");
        GeneratorConfig config = GeneratorConfig.builder().modelsOnly(modelsOnly).build();
        try (OASSDK sdk = new OASSDK(config, null, null)) {
            sdk.loadSpec(specPath);
            sdk.generateApplication("java", "jersey", "com.test.kb", outputDir.toString());
        }
        try (Stream<Path> walk = Files.walk(outputDir)) {
            Path file = walk.filter(p -> p.getFileName().toString().equals(modelFileName))
                    .findFirst()
                    .orElseThrow(() -> new AssertionError(modelFileName + " not found under " + outputDir));
            return Files.readString(file, StandardCharsets.UTF_8);
        }
    }

    @Test
    @DisplayName("Discriminator accepts every branch value; only properties all branches require are @NotNull")
    void discriminatorAndCommonRequired() throws Exception {
        String content = generate("CreateKBEvent.java");

        assertTrue(content.contains(
                "@Pattern(regexp = \"(GENERATIVE_ANSWER)|(CERTIFIED_ANSWER)|(NO_ANSWER)|(ANSWER_RATING)|(ANSWER_FEEDBACK)\")"),
                "eventType must accept every discriminator value, not only the last branch's");
        assertTrue(content.contains("@XmlElement(name = \"eventType\", required = true)"));
        assertTrue(content.contains("@XmlElement(name = \"language\", required = true)"));
        assertTrue(content.contains("@XmlElement(name = \"answerSid\", required = true)"));
        for (String branchOnly : new String[] {"apiVersion", "query", "answerScore", "generationUsage", "noAnswerReason", "rating"}) {
            assertTrue(content.contains("@XmlElement(name = \"" + branchOnly + "\")\n"),
                    branchOnly + " is required by only some branches and must not be @NotNull on the merged bean");
        }
        assertTrue(content.contains("import com.fasterxml.jackson.annotation.JsonIgnore;"));
    }

    @Test
    @DisplayName("Each branch gets an @AssertTrue selected by the discriminator")
    void perBranchAssertTrue() throws Exception {
        String content = generate("CreateKBEvent.java");

        assertTrue(content.contains("""
                    @XmlTransient
                    @JsonIgnore
                    @AssertTrue(message = "When eventType is GENERATIVE_ANSWER, apiVersion, query, answerScore, generationUsage must be set and noAnswerReason, rating must not be set")
                    public boolean isValidGenerativeAnswerEvent() {
                        if (!("GENERATIVE_ANSWER".equals(this.eventType))) {
                            return true;
                        }
                        return this.apiVersion != null
                                && this.query != null
                                && this.answerScore != null
                                && this.generationUsage != null
                                && this.noAnswerReason == null
                                && this.rating == null;
                    }
                """), content);
        assertTrue(content.contains("""
                    public boolean isValidAnswerRatingEvent() {
                        if (!("ANSWER_RATING".equals(this.eventType))) {
                            return true;
                        }
                        return this.query == null
                                && this.answerScore == null
                                && (this.articleReferences == null || this.articleReferences.isEmpty())
                                && (this.topicIds == null || this.topicIds.isEmpty())
                                && this.generationUsage == null
                                && this.noAnswerReason == null
                                && this.rating != null;
                    }
                """), content);
        assertTrue(content.contains("public boolean isValidCertifiedAnswerEvent()"));
        assertTrue(content.contains("public boolean isValidNoAnswerEvent()"));
        assertTrue(content.contains("public boolean isValidAnswerFeedbackEvent()"));
        assertFalse(content.contains("isValidRequiredMutuallyExclusive"),
                "simple oneOf XOR must not also apply to a discriminated oneOf");
    }

    @Test
    @DisplayName("Default generation boxes branch-only numerics so presence checks can see them")
    void defaultModeBoxesBranchOnlyNumerics() throws Exception {
        String content = generate(KB_EVENT_SPEC, false, "CreateKBEvent.java");

        assertTrue(content.contains("private Double answerScore;"), content);
        assertTrue(content.contains("private Integer rating;"), content);
        assertTrue(content.contains("&& this.rating != null;"), "ANSWER_RATING must check rating presence");
        assertTrue(content.contains("this.answerScore != null"), "answer branches must check answerScore presence");
    }

    @Test
    @DisplayName("Discriminator without enum gets allowed values; XOR skipped; no accessor collision")
    void discriminatorWithoutEnum() throws Exception {
        String content = generate(EDGE_CASES_SPEC, true, "Pet.java");

        assertTrue(content.contains("@Pattern(regexp = \"(CAT)|(DOG)\")"),
                "a discriminator with mapping but no enum must still reject unknown values");
        assertFalse(content.contains("isValidRequiredMutuallyExclusive"),
                "simple oneOf XOR must not also apply to a discriminated oneOf");
        assertTrue(content.contains("public Boolean isValidCat() {\n        return validCat;"),
                "the validCat property accessor must be kept");
        assertTrue(content.contains("public boolean isValidCat2() {"),
                "the Cat branch check must not collide with the validCat accessor");
        assertTrue(content.contains("public boolean isValidDog() {"));
    }

    @Test
    @DisplayName("Implicit discriminator values from branch enums; readOnly branch-required fields are not enforced")
    void implicitValuesAndReadOnly() throws Exception {
        String content = generate(EDGE_CASES_SPEC, true, "Shape.java");

        assertTrue(content.contains("@Pattern(regexp = \"(circle)|(square)\")"), content);
        assertTrue(content.contains("if (!(\"circle\".equals(this.shapeType))) {"), content);
        assertTrue(content.contains("this.radius != null"), content);
        int circleAssert = content.indexOf("public boolean isValidCircle");
        assertTrue(circleAssert > 0, content);
        String circleBlock = content.substring(circleAssert, content.indexOf("public boolean isValidSquare", circleAssert));
        assertFalse(circleBlock.contains("this.id != null"),
                "readOnly id must not be required in the Circle branch @AssertTrue");
        assertFalse(circleBlock.contains("id must be set"), circleBlock);
    }

    @Test
    @DisplayName("Branch schemas keep their own required fields")
    void branchModelsUnchanged() throws Exception {
        String content = generate("GenerativeAnswerEvent.java");

        assertTrue(content.contains("@XmlElement(name = \"generationUsage\", required = true)"));
        assertTrue(content.contains("@Pattern(regexp = \"(GENERATIVE_ANSWER)\")"));
        assertFalse(content.contains("@AssertTrue"));
    }
}
