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
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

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

    /** Literals that are no plain names need quotes in rules and conditions, also when they are written. */
    @ParameterizedTest
    @ValueSource(
            strings = {
                "LHS/RHS",
                "a.b",
                "a (in %)",
                "a, b",
                "a & b",
                "a=b",
                "a:b",
                "$a",
                "10",
                "true",
                "_",
                "Water tank"
            })
    void writtenLiteralsCanBeRead(String literal) throws IOException {
        String model = HEADER
                + "E;Which?;Enumeration;" + literal + " | k;1:2;;true\n"
                + "A;A?;Boolean;false | true;;\"if (E.'" + literal + "') {E = '" + literal + "';disAllow(E.'" + literal
                + "');allow(E.'" + literal + "');}\";E.'" + literal + "' || !(E = E.'" + literal + "')\n";
        Path csv = tmp.resolve("literals.csv");
        new DoplerModelWriter().writeCSV(parse(model), csv);

        String written = Files.readString(csv);
        new DoplerModelWriter().writeCSV(parse(written), csv);
        assertEquals(written, Files.readString(csv));
        assertEquals(!"Water tank".equals(literal), written.contains("E = '" + literal + "';"), written);
    }

    /** An enumeration can have only one literal. TraVarT writes this for mandatory features. */
    @ParameterizedTest
    @ValueSource(strings = {"A", "Water tank", "LHS/RHS", "a.b", "a (in %)", "(b)", "a, b", "$"})
    void singleLiteral(String literal) throws IOException {
        String model = HEADER + "E;Which?;Enumeration;" + literal + ";1:1;;true\n";
        Path csv = tmp.resolve("single.csv");
        Path json = tmp.resolve("single.json");
        new DoplerModelWriter().writeCSV(parse(model), csv);
        assertEquals(model, Files.readString(csv));

        new DoplerModelWriter().writeJson(parse(model), json);
        new DoplerModelWriter().writeCSV(readDOPLERModelFromFile(json), csv);
        assertEquals(model, Files.readString(csv));
    }

    /** Decisions and enumeration literals keep their order, and numbers their range. */
    @Test
    void writtenModelIsComplete() throws IOException {
        String model = HEADER
                + "Power;How much power?;Double;0.0 - 100.0;;;true\n"
                + "Engine;Which engine?;Enumeration;Petrol | Electric | Diesel;1:2;;true\n"
                + "Radio;Radio?;Boolean;false | true;;;true\n"
                + "Doors;How many doors?;Double;2.0 - 3.0 | 2.5 - 5.0;;;true\n"
                + "Weight;How much weight?;Double;;;;true\n"
                + "Bluetooth;Bluetooth?;Boolean;false | true;;;getValue(Radio)\n";
        Path csv = tmp.resolve("complete.csv");
        Path json = tmp.resolve("complete.json");
        new DoplerModelWriter().writeCSV(parse(model), csv);
        assertEquals(model, Files.readString(csv));

        new DoplerModelWriter().writeJson(parse(model), json);
        new DoplerModelWriter().writeCSV(readDOPLERModelFromFile(json), csv);
        assertEquals(model, Files.readString(csv));
    }

    /** A single value is a range with two equal limits. */
    @ParameterizedTest
    @CsvSource({
        "0 - 5, 0.0 - 5.0",
        "0-5.5, 0.0 - 5.5",
        "2, 2.0",
        "2 - 2, 2.0",
        "1 | 3, 1.0 | 3.0",
        "0 - 2 | 5, 0.0 - 2.0 | 5.0",
        "5 - 8 | 0 - 2, 5.0 - 8.0 | 0.0 - 2.0",
        "1.5 | 2 - 3 | 4, 1.5 | 2.0 - 3.0 | 4.0",
        "-5, -5.0",
        "-5 - 2, -5.0 - 2.0",
        "-5 - -2, -5.0 - -2.0",
        "-5--2, -5.0 - -2.0",
        "-5.5 - -2.5 | -1, -5.5 - -2.5 | -1.0",
        "0 - 2 | -5 - -2, 0.0 - 2.0 | -5.0 - -2.0",
        "-3 | -1 | 1, -3.0 | -1.0 | 1.0"
    })
    void numberRanges(String range, String written) throws IOException {
        Path csv = tmp.resolve("ranges.csv");
        Path json = tmp.resolve("ranges.json");
        String expected = HEADER + "N;N?;Double;" + written + ";;;true\n";
        new DoplerModelWriter().writeCSV(parse(HEADER + "N;N?;Double;" + range + ";;;true\n"), csv);
        assertEquals(expected, Files.readString(csv));

        new DoplerModelWriter().writeJson(readDOPLERModelFromFile(csv), json);
        new DoplerModelWriter().writeCSV(readDOPLERModelFromFile(json), csv);
        assertEquals(expected, Files.readString(csv));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "abc",
                "1 - 2 - 3",
                "1 2",
                "--5",
                "-5 - 2 - 3",
                "-5 - -2 - -1",
                "- - 5",
                "5 -",
                "-",
                "1 | abc",
                "1 |"
            })
    void invalidNumberRange(String range) {
        assertThrows(DoplerParseException.class, () -> parse(HEADER + "N;N?;Double;" + range + ";;;true\n"));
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
        assertEquals("[S = Water storage]", onlyRule(d, "M").getActions().toString());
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

    // Names as they are written by TraVarT
    @ParameterizedTest
    @ValueSource(
            strings = {
                "Car#",
                "Radio#price#Attribute",
                "Engine*",
                "Water tank",
                "Kconfig-Root",
                "libstdc++",
                "Tür",
                "2G"
            })
    void nameOfDecision(String name) throws IOException {
        Dopler d = parse(HEADER
                + name + ";" + name + "?;Boolean;true | false;;\"if (" + name + " && !B) {B = true;}\";true\n"
                + "B;B?;Boolean;true | false;;\"if (B) {" + name + " = true;}\";" + name + "\n");
        assertEquals(
                name, onlyRule(d, "B").getActions().iterator().next().toString().replace(" = true", ""));
        assertEquals(
                "(getValue(" + name + ") && !getValue(B))",
                onlyRule(d, name).getCondition().toString());
        assertEquals(
                "getValue(" + name + ")",
                decision(d, "B").getVisibilityCondition().toString());
    }

    @ParameterizedTest
    @ValueSource(strings = {"Car#", "Water tank", "two  blanks", "X-1", "libstdc++", "Tür", "2G"})
    void nameOfLiteral(String name) throws IOException {
        Dopler d = parse(HEADER
                + "The tank#;T?;Enumeration;" + name + " | L;1:1;;true\n"
                + "A;A?;Boolean;true | false;;\"if (A) {The tank# = " + name + ";}\";The tank#." + name + "\n");
        assertEquals(
                List.of(name, "L"),
                ((EnumerationDecision) decision(d, "The tank#"))
                        .getEnumeration().getEnumerationLiterals().stream()
                                .map(l -> l.getValue())
                                .toList());
        assertEquals("[The tank# = " + name + "]", onlyRule(d, "A").getActions().toString());
        assertEquals(
                "(getValue(The tank#) = " + name + ")",
                decision(d, "A").getVisibilityCondition().toString());
    }

    // Older files use the name without its blanks
    @Test
    void blanksInReferencesAreOptional() throws IOException {
        Dopler d = parse(HEADER + "S;S?;Enumeration;Dust storage | Water storage;1:1;;true\n"
                + "A;A?;Boolean;true | false;;\"if (A) {S = Waterstorage;}\";S.Duststorage\n");
        assertEquals("[S = Water storage]", onlyRule(d, "A").getActions().toString());
        assertEquals(
                "(getValue(S) = Dust storage)",
                decision(d, "A").getVisibilityCondition().toString());
    }

    @Test
    void numbersInRules() throws IOException {
        Dopler d = parse(HEADER + "N;N?;Double;;;;true\n"
                + "A;A?;Boolean;true | false;;"
                + "\"if (N > -5) {N = -1.0;}if (A) {N = 1.0E10;}if (!A) {N = 2.5E-7;}\";true\n");
        List<Rule> rules = List.copyOf(decision(d, "A").getRules());
        assertEquals("(getValue(N) > -5.0)", rules.get(0).getCondition().toString());
        assertEquals(
                List.of("[N = -1.0]", "[N = 1.0E10]", "[N = 2.5E-7]"),
                rules.stream().map(r -> r.getActions().toString()).toList());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "abc",
                "two words",
                "",
                " a ",
                "a.b",
                "a = b",
                "a (b)",
                "a; b",
                "{a}",
                "a | b",
                "a, b: c",
                "really?",
                "say \"hi\"",
                "if (A) {B}",
                "5",
                "true",
                "models/car.Kconfig"
            })
    void textInRule(String text) throws IOException {
        String model = HEADER + "T;T?;String;;;;false\nU;U?;String;;;;false\n"
                + "A;A?;Boolean;true | false;;"
                + "\"if (A) {T = '" + text + "';U = '" + text + "';}if (!A) {T = 'x';}\";true\n";
        Dopler d = parse(model);
        Rule rule = decision(d, "A").getRules().iterator().next();
        assertEquals(
                "[T = '" + text + "', U = '" + text + "']", rule.getActions().toString());
        Path csv = tmp.resolve("text.csv");
        new DoplerModelWriter().writeCSV(d, csv);
        assertEquals(describe(d), describe(readDOPLERModelFromFile(csv)));
    }

    @Test
    void textsThatAreNotSupported() {
        String decisions = HEADER + "T;T?;String;;;;true\nN;N?;Double;;;;true\nA;A?;Boolean;true | false;;";
        // The encoders would compare different strings
        assertParseError(decisions + "if (T = 'a') {T = 'b';};true\n", "in a model that also compares strings");
        assertParseError(decisions + "if (A) {N = 'b';};true\n", "not a string decision");
    }

    @Test
    void enumerationWithQuotedLiteral() throws IOException {
        Dopler d = parse(HEADER + "S;S?;Enumeration;Dust storage | Water storage;1:1;;true\n"
                + "A;A?;Boolean;true | false;;\"if (S = 'Dust storage') {S = 'Water storage';}\";true\n");
        assertEquals("[S = Water storage]", onlyRule(d, "A").getActions().toString());
        assertEquals(
                "(getValue(S) = Dust storage)", onlyRule(d, "A").getCondition().toString());
    }

    @Test
    void questionWithoutText() throws IOException {
        assertEquals(
                "?",
                decision(parse(HEADER + "A;?;Boolean;true | false;;;true\n"), "A")
                        .getQuestion());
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
                        + " range=" + x.getValidityConditions()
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
