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
package edu.kit.dopler.io.antlr;

import edu.kit.dopler.exceptions.DoplerParseException;
import edu.kit.dopler.io.antlr.resources.DoplerParser.*;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.antlr.v4.runtime.ParserRuleContext;

/**
 * The parse-tree parts that describe one decision: one CSV row or one JSON object.
 *
 * <p>CSV cells are assigned by their column (taken from the header row), not by
 * the grammar alternative they happen to match. A cell is parsed by whichever
 * {@code field} alternative fits first, so an ID such as {@code Cardinality} or
 * {@code Boolean} is parsed as a header or type keyword. Reading cells by column
 * makes the meaning of a cell independent of its token type.
 */
final class DoplerRow {

    static final String COL_ID = "ID";
    static final String COL_QUESTION = "Question";
    static final String COL_TYPE = "Type";
    static final String COL_RANGE = "Range";
    static final String COL_CARDINALITY = "Cardinality";
    static final String COL_RULES = "Constraint/Rule";
    static final String COL_VISIBILITY = "Visible/relevant if";
    private static final List<String> COLUMNS =
            List.of(COL_ID, COL_QUESTION, COL_TYPE, COL_RANGE, COL_CARDINALITY, COL_RULES, COL_VISIBILITY);

    /** Row or JSON object, used for error locations. */
    final ParserRuleContext origin;

    String id = "";
    ParserRuleContext idCtx;
    ParserRuleContext question;
    ParserRuleContext type;
    ParserRuleContext range;
    ParserRuleContext cardinality;
    ParserRuleContext rules;
    ParserRuleContext visibility;

    private DoplerRow(ParserRuleContext origin) {
        this.origin = origin;
    }

    /** Collects the decision descriptions of a CSV or JSON document in document order. */
    static List<DoplerRow> collect(DocumentContext document, String fileName) {
        if (document.csvFile() != null) {
            return collectCsv(document.csvFile(), fileName);
        }
        if (document.jsonDocument() != null) {
            return collectJson(document.jsonDocument());
        }
        return List.of();
    }

    private static List<DoplerRow> collectCsv(CsvFileContext csv, String fileName) {
        Map<String, Integer> columns = new HashMap<>();
        List<FieldContext> header = csv.hdr().row().field();
        for (int i = 0; i < header.size(); i++) {
            String name = DecisionParserBase.rawText(header.get(i));
            // Tolerate junk before a column name, e.g. "model.csvID" from a pasted file name
            for (String known : COLUMNS) {
                if (name.endsWith(known)) {
                    name = known;
                    break;
                }
            }
            columns.putIfAbsent(name, i);
        }
        for (String required : List.of(COL_ID, COL_TYPE)) {
            if (!columns.containsKey(required)) {
                throw new DoplerParseException(String.format(
                        "%s:%d: header has no column '%s'",
                        fileName, csv.hdr().getStart().getLine(), required));
            }
        }

        List<DoplerRow> rows = new ArrayList<>();
        for (RowContext rowCtx : csv.row()) {
            List<FieldContext> fields = rowCtx.field();
            if (fields.stream().allMatch(f -> f.getText().isEmpty())) {
                continue; // blank line
            }
            DoplerRow row = new DoplerRow(rowCtx);
            row.idCtx = cell(fields, columns, COL_ID);
            row.id = DecisionParserBase.rawText(row.idCtx);
            row.question = cell(fields, columns, COL_QUESTION);
            row.type = cell(fields, columns, COL_TYPE);
            row.range = cell(fields, columns, COL_RANGE);
            row.cardinality = cell(fields, columns, COL_CARDINALITY);
            row.rules = cell(fields, columns, COL_RULES);
            row.visibility = cell(fields, columns, COL_VISIBILITY);
            rows.add(row);
        }
        return rows;
    }

    private static FieldContext cell(List<FieldContext> fields, Map<String, Integer> columns, String column) {
        Integer index = columns.get(column);
        return index == null || index >= fields.size() ? null : fields.get(index);
    }

    private static List<DoplerRow> collectJson(JsonDocumentContext json) {
        List<DoplerRow> rows = new ArrayList<>();
        if (json.jsonValue() == null) {
            return rows;
        }
        for (JsonObjectContext object : json.jsonValue().jsonObject()) {
            if (object.jsonId() == null) {
                continue; // empty object
            }
            DoplerRow row = new DoplerRow(object);
            row.idCtx = object.jsonId();
            row.id = object.jsonId().getText();
            for (JsonPairContext pair : object.jsonPair()) {
                if (pair.QUESTION_KEY() != null) {
                    row.question = pair.question() != null ? pair.question() : pair.jsonText();
                } else if (pair.TYPE_KEY() != null) {
                    row.type = pair.decisionType();
                } else if (pair.RANGE_KEY() != null) {
                    row.range = pair.range() != null ? pair.range() : pair.singleLiteral();
                } else if (pair.CARDINALITY_KEY() != null) {
                    row.cardinality = pair.cardinality();
                } else if (pair.CONSTRAINT_RULE_KEY() != null) {
                    row.rules = pair.drule();
                } else if (pair.VISIBLE_RELEVANT_KEY() != null) {
                    row.visibility = pair.decisionVisibilityCallExpression();
                }
            }
            rows.add(row);
        }
        return rows;
    }
}
