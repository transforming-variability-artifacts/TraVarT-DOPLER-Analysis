/*******************************************************************************
 * SPDX-License-Identifier: MPL-2.0
 *
 * Copyright (c) 2026 Karlsruhe Institute of Technology (KIT)
 * KASTEL - Dependability of Software-intensive Systems
 *
 * This Source Code Form is subject to the terms of the Mozilla
 * Public License, v. 2.0. If a copy of the MPL was not distributed
 * with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *******************************************************************************/
package edu.kit.dopler.parser;

import static edu.kit.dopler.common.DoplerUtils.readDOPLERModelFromFile;
import static org.junit.jupiter.api.Assertions.*;

import edu.kit.dopler.exceptions.DoplerParseException;
import edu.kit.dopler.io.DoplerModelWriter;
import edu.kit.dopler.model.Dopler;
import edu.kit.dopler.model.basic.Rule;
import edu.kit.dopler.model.decisions.Decision;
import edu.kit.dopler.model.decisions.EnumerationDecision;
import edu.kit.dopler.model.decisions.IDecision;
import edu.kit.dopler.model.expressions.EnumeratorLiteralExpression;
import edu.kit.dopler.model.expressions.Equals;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

public class ParserTest {

    private static final String HEADER = "ID;Question;Type;Range;Cardinality;Constraint/Rule;Visible/relevant if\n";

    /**
     * Models in the corpus that are invalid and that earlier parser versions accepted
     * by silently dropping the offending element. Expected error message fragments.
     */
    private static final Map<String, String> INVALID_MODELS = Map.of(
            "DeploymentAndConfiguration.csv", "assigns a Boolean to a decision that is not Boolean",
            "WikiMatrix.csv", "'LicenseCostFee' in 'LicenseCostFee.DifferentLicenses' is not an enumeration",
            "WorkloadCharacterisation.csv", "decision 'PeakUpdateRates' has no type",
            "VacuumRobot2.csv", "'App' in 'App.Email' is not an enumeration");

    @TempDir
    Path tmp;

    static Stream<Path> modelFiles() throws IOException {
        return Files.walk(Paths.get("src/test/resources/modelCSVs/")).filter(Files::isRegularFile);
    }

    static Stream<Path> validModelFiles() throws IOException {
        return Files.walk(Paths.get("src/test/resources/"))
                .filter(p -> p.toString().endsWith(".csv"))
                .filter(p -> !INVALID_MODELS.containsKey(p.getFileName().toString()));
    }

    @ParameterizedTest
    @MethodSource("modelFiles")
    void testParseOfAllDM(Path file) throws IOException {
        String expectedError = INVALID_MODELS.get(file.getFileName().toString());
        if (expectedError == null) {
            assertNotNull(readDOPLERModelFromFile(file));
        } else {
            DoplerParseException e = assertThrows(DoplerParseException.class, () -> readDOPLERModelFromFile(file));
            assertTrue(e.getMessage().contains(expectedError), e.getMessage());
        }
    }

    /** Writing a parsed model as CSV and JSON and parsing it again yields the same model. */
    @ParameterizedTest
    @MethodSource("validModelFiles")
    void testRoundTrip(Path file) throws IOException {
        Dopler original = readDOPLERModelFromFile(file);
        Path csv = tmp.resolve("rt.csv");
        Path json = tmp.resolve("rt.json");
        new DoplerModelWriter().writeCSV(original, csv);
        new DoplerModelWriter().writeJson(original, json);
        assertEquals(describe(original), describe(readDOPLERModelFromFile(csv)), "CSV round trip");
        assertEquals(describe(original), describe(readDOPLERModelFromFile(json)), "JSON round trip");
    }

    // M1: expressions inside an action must not become the rule condition
    @Test
    void actionDoesNotReplaceRuleCondition() throws IOException {
        Dopler d = parse(HEADER
                + "A;Which A?;Enumeration;a | b | c;1:3;;true\n"
                + "B;Which B?;Enumeration;e | f;1:1;;true\n"
                + "C;Which C?;Enumeration;g | h;1:1;if (!(A.b && !D) || !D) {B = B.f;};true\n"
                + "D;D?;Boolean;true | false;;;true\n");
        Rule rule = onlyRule(d, "C");
        assertEquals(
                "(!((getValue(A) = b) && !getValue(D)) || !getValue(D))",
                rule.getCondition().toString());
        assertEquals("[B = f]", rule.getActions().toString());
    }

    // M2: an ID that is a lexer keyword is a decision of its own and can be referenced
    @Test
    void keywordAsDecisionId() throws IOException {
        Dopler d = parse(HEADER
                + "BindingTime;Which BindingTime?;Enumeration;CompileTime | Runtime;1:2;;Cardinality\n"
                + "Cardinality;Cardinality?;Boolean;true | false;;if (Cardinality) {Type = true;};true\n"
                + "Type;Type?;Boolean;true | false;;;isTaken(Cardinality)\n");
        assertEquals(3, d.getDecisions().size());
        assertEquals(
                "getValue(Cardinality)",
                decision(d, "BindingTime").getVisibilityCondition().toString());
        assertEquals("[Type = true]", onlyRule(d, "Cardinality").getActions().toString());
        assertEquals(
                "isTaken(Cardinality)",
                decision(d, "Type").getVisibilityCondition().toString());
    }

    // M3: D = D.L and D == L in a condition mean getValue(D) = L
    @Test
    void enumerationComparisonInCondition() throws IOException {
        Dopler d = parse(HEADER
                + "O;O?;Enumeration;Sensor | AI;1:2;\"if (O = O.AI) {C = true;}if (O == Sensor) {C = false;}\";true\n"
                + "M;M?;Boolean;true | false;;\"if (M) {S = S.'Water storage';}\";true\n"
                + "C;C?;Boolean;true | false;;;true\n"
                + "S;S?;Enumeration;Dust storage | Water storage;1:1;;true\n");
        List<String> conditions = decision(d, "O").getRules().stream()
                .map(r -> r.getCondition().toString())
                .toList();
        assertEquals(List.of("(getValue(O) = AI)", "(getValue(O) = Sensor)"), conditions);
        assertEquals("[S = Waterstorage]", onlyRule(d, "M").getActions().toString());
    }

    // M5: Number is accepted as a type; a missing type is an error
    @Test
    void numberTypeAndMissingType() throws IOException {
        Dopler d = parse(HEADER + "N;N?;Number;;;;true\n");
        assertEquals(Decision.DecisionType.NUMBER, decision(d, "N").getDecisionType());
        assertParseError(HEADER + "N;N?;;;;;true\n", "has no type");
    }

    // D.L refers to the literal of D, also when another enumeration has a literal L
    @Test
    void literalIsResolvedInItsOwnEnumeration() throws IOException {
        Dopler d = parse(HEADER + "X;X?;Enumeration;a | b;1:1;;true\n" + "Y;Y?;Enumeration;a | b;1:1;;X.a\n");
        Equals visibility = (Equals) decision(d, "Y").getVisibilityCondition();
        EnumeratorLiteralExpression literal = (EnumeratorLiteralExpression) visibility.getRightExpression();
        EnumerationDecision x = (EnumerationDecision) decision(d, "X");
        assertTrue(x.getEnumeration().getEnumerationLiterals().stream()
                .anyMatch(l -> l == literal.getEnumerationLiteral()));
    }

    // M9: literals and rules keep their file order
    @Test
    void orderIsDeterministic() throws IOException {
        String model = HEADER
                + "E;E?;Enumeration;z | y | x | w | v;1:5;\"if (true) {F = true;}if (false) {F = false;}"
                + "if (E.z) {E = y;}\";true\n"
                + "F;F?;Boolean;true | false;;;true\n";
        EnumerationDecision e = (EnumerationDecision) decision(parse(model), "E");
        assertEquals(
                List.of("z", "y", "x", "w", "v"),
                e.getEnumeration().getEnumerationLiterals().stream()
                        .map(l -> l.getValue())
                        .toList());
        assertEquals(
                List.of("true", "false", "(getValue(E) = z)"),
                e.getRules().stream().map(r -> r.getCondition().toString()).toList());
    }

    @Test
    void invalidReferencesAreErrors() {
        assertParseError(HEADER + "A;A?;Boolean;true | false;;if (B) {A = true;};true\n", "unknown decision 'B'");
        assertParseError(
                HEADER + "A;A?;Boolean;true | false;;if (A) {E = q;};true\nE;E?;Enumeration;x | y;1:1;;true\n",
                "'q' is not a literal of 'E'");
        assertParseError(
                HEADER + "A;A?;Boolean;true | false;;;E.q\nE;E?;Enumeration;x | y;1:1;;true\n",
                "'q' is not a literal of 'E'");
        assertParseError(
                HEADER + "A;A?;Boolean;true | false;;if (A) {E = true;};true\nE;E?;Enumeration;x | y;1:1;;true\n",
                "not Boolean");
        assertParseError(HEADER + "A;A?;Boolean;;;;true\nA;A?;Boolean;;;;true\n", "duplicate decision ID 'A'");
        assertParseError(HEADER + "true;T?;Boolean;;;;true\n", "cannot be used as a decision ID");
        assertParseError(HEADER + "A;A?;Boolean;;;if (A) A = true;;true\n", "syntax error");
    }

    // ------------------------------------------------------------------ helpers

    private Dopler parse(String content) throws IOException {
        Path file = tmp.resolve("model.csv");
        Files.writeString(file, content);
        return readDOPLERModelFromFile(file);
    }

    private void assertParseError(String content, String expected) {
        DoplerParseException e = assertThrows(DoplerParseException.class, () -> parse(content));
        assertTrue(e.getMessage().contains(expected), e.getMessage());
    }

    private static IDecision<?> decision(Dopler d, String id) {
        return d.getDecisions().stream()
                .filter(x -> x.getDisplayId().equals(id))
                .findFirst()
                .orElseThrow();
    }

    private static Rule onlyRule(Dopler d, String id) {
        assertEquals(1, decision(d, id).getRules().size());
        return decision(d, id).getRules().iterator().next();
    }

    /** Order-independent description of the semantic content of a model. */
    private static String describe(Dopler d) {
        return d.getDecisions().stream()
                .map(x -> x.getDisplayId() + "[" + x.getDecisionType() + "]"
                        + (x instanceof EnumerationDecision e
                                ? e.getEnumeration().getEnumerationLiterals().stream()
                                                .map(l -> l.getValue())
                                                .sorted()
                                                .toList()
                                        + " " + e.getMinCardinality() + ":" + e.getMaxCardinality()
                                : "")
                        + " vis=" + x.getVisibilityCondition()
                        + " rules="
                        + x.getRules().stream()
                                .map(r -> r.getCondition() + " -> "
                                        + r.getActions().stream()
                                                .map(Object::toString)
                                                .sorted()
                                                .toList())
                                .sorted()
                                .toList())
                .sorted()
                .collect(Collectors.joining("\n"));
    }
}
