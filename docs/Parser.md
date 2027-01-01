# DOPLER Decision Parser
The DOPLER parser is ANTLR-based with separate lexer and parser grammars and processes an input file (JSON or CSV) in two consecutive listener passes — first to create the Decision objects, second to parse and attach expressions (constraints / visibility conditions) to those previously created decisions. 

This two-pass / multi-listening design is necessary because the input must not enforce a fixed order of decisions and expressions: only after all decisions exist can references like getValue(X) or isTaken(Y) be reliably resolved.

## Setup
Reads the input from the file and creates the corresponding lexer, tokens and parser.
```
		String fileName = "dm_dopler.json";
		CharStream input = CharStreams.fromFileName(fileName);
		DoplerLexer lexer = new DoplerLexer(input);
		CommonTokenStream tokens = new CommonTokenStream(lexer);
		DoplerParser parser = new DoplerParser(tokens);
```
## Create Parse Tree
Creates the corresponding parse tree of the earlier input, by calling the first parser rule. The tree can be traversed with a ParseTreeWalker.
```
        ParseTree tree = parser.document(); 
        ParseTreeWalker walker = new ParseTreeWalker();
```

## Two-Pass Walk
Performs two consecutive listener walks: the first constructs all decisions, and the second parses expressions and attaches them to their corresponding decisions.
```
		DoplerDecisionCreator decisionCreator = new DoplerDecisionCreator(fileName);
		walker.walk(decisionCreator, tree);
		DoplerExpressionParser expressionParser = new DoplerExpressionParser(decisionCreator.getDopler());
		walker.walk(expressionParser, tree);
```

## Names and Texts
- **Names** of decisions and literals consist of letters (also `ä` or `é`), digits and `_ * # + -`, and can have several words, e.g., `Water tank`. The blanks belong to the name. In a reference to a literal, they can be left out. A name cannot start with the word `if`, `true` or `false`.
- **Literals** can contain all other characters in the range, e.g., `CPU utilization (in %)`. A reference then needs quotes: `D.'CPU utilization (in %)'`. The writer adds them where they are necessary. Not possible are literals with a word that starts with a minus, or with digits and a minus, e.g., `1-a`, and the words `if`, `allow`, `disAllow`, `isTaken` and `getValue` alone.
- **Ranges** of a number decision are separated by `|`, and a range can also be a single value, e.g., `0 - 2 | 5 - 8 | 10`. The value must be in one of them. The limits can be negative, e.g., `-5 - -2`.
- **Numbers** in rules and conditions can be negative and have an exponent, e.g., `-1.0` or `2.5E-7`.
- **Texts** in rules, e.g., `T = 'a (b); c'`, can contain every character except a single quote and a line break.

A rule can set a string decision, but not in a model that also compares a string decision with a text. The encoders would compare different strings, so the parser reports an error.

## Generated Classes
The classes in `edu.kit.dopler.io.antlr.resources` are generated from the grammars in `src/main/resources/antlr` with ANTLR 4.13.2:
```
antlr4 -package edu.kit.dopler.io.antlr.resources DoplerLexer.g4
antlr4 -package edu.kit.dopler.io.antlr.resources DoplerParser.g4
```
Afterwards, `mvn spotless:apply` adds the license header and formats them.

## Extract Dopler Model
After walking through both listeners, the resulting Dopler model can be obtained from the DoplerExpressionParser.
```
		Dopler dopler = expressionParser.getDopler();
```

## Write Dopler Model
The DoplerModelWriter can be used to export the parsed model either as JSON or CSV.
```
		DoplerModelWriter dmw = new DoplerModelWriter();
		dmw.writeCSV(dopler, Paths.get("output_dm_dopler.csv"));
		dmw.writeJson(dopler, Paths.get("output_dm_dopler.json"));
```
