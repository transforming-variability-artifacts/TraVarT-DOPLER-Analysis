/*******************************************************************************
 * SPDX-License-Identifier: MPL-2.0
 *
 * This Source Code Form is subject to the terms of the Mozilla
 * Public License, v. 2.0. If a copy of the MPL was not distributed
 * with this file, You can obtain one at
 * https://mozilla.org/MPL/2.0/.
 *
 * Contributors:
 * 	@author David Kowal
 * 	@author Kevin Feichtinger
 *
 * Copyright 2024 Karlsruhe Institute of Technology (KIT)
 * KASTEL - Dependability of Software-intensive Systems
 *******************************************************************************/

parser grammar DoplerParser;

options {tokenVocab = DoplerLexer;}

document
    : jsonDocument
    | csvFile
    ;


// JSON File Structure
jsonDocument
    : LBRACE jsonValue? RBRACE EOF
    ;

jsonValue
    : DQ DOPLER_KEY DQ COLON LBRACE (jsonObject COMMA?)* RBRACE
    | LBRACE RBRACE
    ;

jsonObject
    : DQ jsonId DQ COLON LBRACE (jsonPair COMMA?)* RBRACE
    | LBRACE RBRACE
    ;

jsonPair
    : QUESTION_KEY DQ (question | DQ DQ | jsonText) DQ
    | DQ TYPE_KEY DQ COLON DQ (decisionType | DQ DQ | ) DQ
    | DQ RANGE_KEY DQ COLON DQ (range | singleLiteral | DQ DQ | ) DQ
    | DQ CARDINALITY_KEY DQ COLON DQ (cardinality | DQ DQ | ) DQ
    | DQ CONSTRAINT_RULE_KEY DQ COLON (drule | DQ DQ |  )
    | DQ VISIBLE_RELEVANT_KEY DQ COLON DQ (decisionVisibilityCallExpression | DQ DQ | ) DQ
    ;


// Any text up to the closing quote, e.g. a question that does not end with '?'
jsonText
    : (~DQ)*
    ;

// Parsing Rules

// CSV file structure
csvFile
    : hdr row+ EOF
    ;

hdr
    : row
    ;

row
    : field (SEMICOLON field)* CR? LF
    ;

field
    : drule
    | id
    | question
    | decisionType
    | cardinality
    | range
    | decisionVisibilityCallExpression
    | header
    | IDENTIFIER
    | singleLiteral
    |
    ;

header
    : QUESTION_KEY
    | TYPE_KEY
    | RANGE_KEY
    | CARDINALITY_KEY
    | CONSTRAINT_RULE_KEY
    | VISIBLE_RELEVANT_KEY
    ;

// Parsing Rules for specific elements
id
    : IDENTIFIER
    ;

jsonId
    : decisionName
    ;

// Name of a decision in a reference. Besides plain identifiers, this admits the
// header and type keywords, so that decisions such as "Cardinality" or "Type"
// can be referenced in rules and visibility conditions.
decisionName
    : IDENTIFIER
    | TYPE_KEY
    | RANGE_KEY
    | CARDINALITY_KEY
    | DOPLER_KEY
    | NumberDecision
    | EnumerationDecision
    | BooleanDecision
    | StringDecision
    ;

cardinality
    : DoubleLiteralExpression COLON DoubleLiteralExpression
    ;

// Question
question
    : QUESTION
    ;

// Range
range
    : rangeItem (rangeItem)*(PIPE rangeItem (rangeItem)*)+
    | signedRange
    ;

// A range with a negative upper limit, e.g. -5 - -2
signedRange
    : MINUS? DoubleLiteralExpression MINUS MINUS? DoubleLiteralExpression
    ;

// The only literal of an enumeration, e.g. LHS/RHS. Cells are read by their column, so this is the last
// alternative of a field: everything that fits to another one is parsed as that.
singleLiteral
    : rangeItem+
    ;

rangeItem
    : IDENTIFIER
    | specialCharacter
    | signedRange
    | expression
    | subrange
    | cardinality
    | QUESTION
    | header
    ;

specialCharacter
    : RPAREN | LPAREN | LBRACE | RBRACE | COLON | ANPERSAND | PERCENT | COMMA | SPECIAL_CHAR
    ;

subrange
    : expression (( AND | OR | EQUALS | GREATER_THAN | LESS_THAN | LESS_EQUALS | GREATER_EQUALS) expression)*
    ;

// Expressions
expression
    : LPAREN expression RPAREN              # parenthesizedExpression
    | NOT expression                        # unaryExpression
    | ISTAKEN LPAREN decisionName RPAREN      # isTaken
    | GETVALUE LPAREN decisionName RPAREN     # decisionValueCallExpression
    | expression (EQUALS | SET) expression  # equalityExpression
    | expression GREATER_THAN expression    # greaterThanExpression
    | expression LESS_THAN expression       # lessThanExpression
    | expression GREATER_EQUALS expression  # greaterEqualsExpression
    | expression LESS_EQUALS expression     # lessEqualsExpression
    | expression AND expression             # andExpression
    | expression OR expression              # orExpression
    | expression XOR expression             # xorExpression
    | literalExpression                     # primaryLiteral
    | decisionName                          # decisionValueCallExpression
    ;

// Re-add this rule so DoplerExpressionParser.java still finds the class
decisionVisibilityCallExpression
    : expression
    ;

// Literal Expressions
literalExpression
    : enumerationLiteralExpression
    | booleanLiteralExpression
    | stringLiteralExpression
    | doubleLiteralExpression
    ;

enumerationLiteralExpression
    : EnumerationLiteralExpression
    ;

booleanLiteralExpression
    : BooleanLiteralExpression
    ;

stringLiteralExpression
    : StringLiteralExpression
    ;

doubleLiteralExpression
    : MINUS? DoubleLiteralExpression
    ;


// Decision Types
decisionType
    : NumberDecision
    | EnumerationDecision
    | BooleanDecision
    | StringDecision
    ;

// Action and Rule Definitions
drule
    : DQ drule DQ
    | drule drule
    | IF LPAREN? expression RPAREN? LBRACE (action SEMICOLON?)+ RBRACE
    ;

action
    : valueRestrictionAction
    ;

valueRestrictionAction
    : allows
    | disallows
    | enForce
    ;

allows
    : ALLOW LPAREN decisionName RPAREN
    | ALLOW LPAREN EnumerationLiteralExpression RPAREN
    ;

disallows
    : DISALLOW LPAREN decisionName RPAREN
    | DISALLOW LPAREN EnumerationLiteralExpression RPAREN
    ;

enForce
    : booleanEnForce
    | doubleEnForce
    | stringEnForce
    | enumEnForce
    ;

enumEnForce
    : decisionName SET (rangeItem)*
    ;

stringEnForce
    : decisionName SET StringLiteralExpression
    ;

booleanEnForce
    : decisionName SET BooleanLiteralExpression
    ;

doubleEnForce
    : decisionName SET doubleLiteralExpression
    ;
