package org.sandbox.citation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.xpath.XPathFactory;
import org.junit.jupiter.api.Test;

/** Offline release checks against reviewed Zenodo records. No network or credentials needed. */
class MavenCitationTest {
    private static final String CONCEPT = "10.5281/zenodo.20941683";
    private static final String ARCHIVE = "10.5281/zenodo.25217407";
    private static final String RELEASE = "1.3.12";
    private static final Map<String, String> SOURCES = Map.of(
            "10.5281/zenodo.25141550", "software");

    private static String pom(Path file, String expression) throws Exception {
        var factory = DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        var document = factory.newDocumentBuilder().parse(file.toFile());
        return XPathFactory.newInstance().newXPath().evaluate("/project/" + expression, document).strip();
    }

    private static JsonNode parse(ObjectMapper mapper, Path path) throws Exception {
        return mapper.enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION.mappedFeature())
                .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).readTree(path.toFile());
    }

    @Test
    void softwareIdentity() throws Exception {
        Path root = Path.of(".");
        JsonNode cff = parse(new ObjectMapper(new YAMLFactory()), root.resolve("CITATION.cff"));
        JsonNode archive = parse(new ObjectMapper(), root.resolve(".zenodo.json"));
        assertEquals("software", archive.path("upload_type").asText());
        assertEquals("software", cff.path("type").asText());
        assertEquals("Sandbox", cff.path("title").asText());
        assertEquals(cff.get("title"), archive.get("title"));
        assertEquals("https://github.com/carstenartur/sandbox", cff.path("repository-code").asText());
        assertEquals(cff.path("license").asText(), archive.path("license").asText());
        assertEquals("https://orcid.org/" + archive.at("/creators/0/orcid").asText(),
                cff.at("/authors/0/orcid").asText());
        assertEquals("doi", cff.at("/identifiers/0/type").asText());
        assertEquals(CONCEPT, cff.at("/identifiers/0/value").asText());
        assertFalse(cff.has("doi"), "Do not assign a historical DOI to the current source");
        assertFalse(archive.has("doi"), "Zenodo assigns a new DOI for each release");
        String version = pom(root.resolve("pom.xml"), "version");
        assertTrue(version.matches("[0-9]+[.][0-9]+[.][0-9]+(-SNAPSHOT)?"), version);
        assertFalse(cff.has("version"), "Sandbox derives its release version from the Git tag");
        assertFalse(archive.has("version"), "Use the release tag for the archive version");
    }

    @Test
    void referenceTargetsAndBadges() throws Exception {
        Path root = Path.of(".");
        JsonNode cff = parse(new ObjectMapper(new YAMLFactory()), root.resolve("CITATION.cff"));
        JsonNode archive = parse(new ObjectMapper(), root.resolve(".zenodo.json"));
        verifyLinks(root, cff, archive);
    }

    @Test
    void rejectsWrongVersionDoiAndRelation() throws Exception {
        Path root = Path.of(".");
        JsonNode cff = parse(new ObjectMapper(new YAMLFactory()), root.resolve("CITATION.cff"));
        JsonNode archive = parse(new ObjectMapper(), root.resolve(".zenodo.json"));
        verifyLinks(root, cff, archive);
        JsonNode links = archive.path("related_identifiers");
        ObjectNode ref = (ObjectNode) java.util.stream.StreamSupport.stream(links.spliterator(), false)
                .filter(link -> "doi".equals(link.path("scheme").asText())
                        && "references".equals(link.path("relation").asText()))
                .findFirst().orElseThrow();
        String original = ref.get("identifier").asText();
        ref.put("identifier", CONCEPT);
        assertThrows(AssertionError.class, () -> verifyLinks(root, cff, archive));
        ref.put("identifier", original);
        ref.put("relation", "isPartOf");
        assertThrows(AssertionError.class, () -> verifyLinks(root, cff, archive));
    }

    private static void verifyLinks(Path root, JsonNode cff, JsonNode archive) throws Exception {
        Set<String> targets = new HashSet<>();
        for (JsonNode ref : archive.path("related_identifiers")) {
            String id = ref.path("identifier").asText();
            assertTrue(targets.add(id), "Duplicate " + id);
            if ("references".equals(ref.path("relation").asText())) {
                assertTrue(SOURCES.containsKey(id), "Unverified reference " + id);
                assertEquals(SOURCES.get(id), ref.path("resource_type").asText(), id);
                assertEquals(id.startsWith("https://") ? "url" : "doi", ref.path("scheme").asText(), id);
            } else {
                assertFalse(SOURCES.containsKey(id), "Wrong relation for " + id);
            }
        }
        assertTrue(targets.containsAll(SOURCES.keySet()), targets.toString());
        Set<String> citations = new HashSet<>();
        for (JsonNode ref : cff.path("references")) {
            String id = ref.path("doi").asText(ref.path("url").asText());
            assertEquals(id.startsWith("https://") ? "url" : "doi", ref.has("doi") ? "doi" : "url", id);
            assertEquals("publication-report".equals(SOURCES.get(id)) ? "report" : "software",
                    ref.path("type").asText(), id);
            assertTrue(citations.add(id), "Duplicate citation " + id);
        }
        assertEquals(SOURCES.keySet(), citations);
        assertTrue(targets.contains(cff.path("repository-code").asText()), "Missing repository link");
        String readme = Files.readString(root.resolve("README.md"));
        assertTrue(readme.contains("## AI-use disclosure"));
        assertTrue(readme.contains("AI-assisted contributions from GitHub Copilot"));
        assertTrue(readme.contains("https://github.com/carstenartur/sandbox/pull/1637"));
        assertTrue(readme.contains("https://github.com/carstenartur/sandbox/commit/6254d02c62c7c7aa8ae16f2c5491df49dd7cbb9a"));
        assertTrue(readme.contains("verification is not independent human review."));
        String citation = Files.readString(root.resolve("CITATION.md"));
        assertTrue(readme.contains("https://zenodo.org/badge/DOI/" + CONCEPT
                + ".svg)](https://doi.org/" + CONCEPT + ")"));
        assertTrue(citation.contains("https://doi.org/" + CONCEPT));
        for (String text : new String[] { readme, citation }) {
            assertTrue(text.contains(" " + RELEASE + "](https://doi.org/" + ARCHIVE + ")"));
            for (String id : SOURCES.keySet()) {
                assertTrue(text.contains(id), "Missing citation " + id);
            }
        }
    }

    @Test
    void sdkMatchesCitedSource() throws Exception {
        Path module = Path.of("sandbox_math_cleanup/pom.xml");
        String dependency = "dependencies/dependency[groupId='io.github.carstenartur'"
                + " and artifactId='regelsuche-optimization-sdk']";
        assertEquals("${regelsuche.version}", pom(module, dependency + "/version"));
        assertEquals("0.5.5", pom(Path.of("pom.xml"), "properties/regelsuche.version"));
    }
}
