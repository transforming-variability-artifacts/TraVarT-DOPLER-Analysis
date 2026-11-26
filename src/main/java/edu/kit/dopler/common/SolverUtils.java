package edu.kit.dopler.common;


import edu.kit.dopler.model.Dopler;
import edu.kit.dopler.model.IDecision;

import java.io.*;
import java.util.Scanner;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public final class SolverUtils {

    // Path to the Z3 executable. Defaults to "z3" (resolved via PATH) but can be overridden at runtime.
    private static String z3Executable = "z3";

    /**
     * Configure the path to the Z3 binary (e.g., /usr/local/bin/z3 or C:\\z3\\bin\\z3.exe).
     * If not set, defaults to "z3" and relies on your PATH.
     */
    public static void setZ3Path(String path) {
        if (path != null && !path.isBlank()) {
            z3Executable = path;
        }
    }

    /**
     * Gets the smt stream of the dopler model and adds the comment (check-sat) and
     * then calls the satSolver with the stream
     *
     * @param builder Stream Builder of the DOPLER MODEL which should be fed into
     *                the solver
     * @return True if the encoding is sat or false if the encoding is unsat
     * @throws Exception
     */
    public static boolean checkSat(final Stream.Builder<String> builder) throws Exception {

        // needs to be added to retrieve sat/unsat from the solver
        builder.add("(check-sat)");
        // builder.add("(get-model)");
        builder.add("(exit)");
        final Stream<String> stream = builder.build();
        final Scanner scanner = satSolver(stream,true);
        if (scanner == null) {
            throw new Exception();
        }
        while (scanner.hasNextLine()) {
            final String line = scanner.nextLine();
            if (line.equals("sat")) {
                return true;
            }
            if (line.equals("unsat")) {
                return false;
            }
        }
        throw new Exception();
    }

    public static int getAmountOfConfigs(final Dopler dopler) {
        final int amount = getAmountOfConfigs(dopler, dopler.toSMTStream());
        System.out.println("SMT DOPLER variants: " + amount);
        return amount;
    }

    public static int getAmountOfConfigs(final Dopler dopler, final String asserts) {
        final Stream.Builder<String> builder = dopler.toSMTStream();
        builder.add(asserts);
        final int amount = getAmountOfConfigs(dopler, builder);
        System.out.println(amount);
        return amount;
    }

    static int getAmountOfConfigsUVLSMT(final String encoding, final String asserts) {
        final Stream.Builder<String> builder = Stream.builder();
        builder.add(encoding);
        //System.out.println(encoding);
        final int amount = getAmountOfConfigsUVLSMT(encoding, builder);
        System.out.println("UVL variants: " + amount);
        return amount;
    }

    public static void checkForAnomalies(final Dopler dopler) {

        checkForDeadDecisions(dopler);
        checkForDeadDecisionValues(dopler);
        checkForFalseOptionalDecisionValues(dopler);

    }

    public static void checkForFalseOptionalDecisionValues(final Dopler dopler) {
        Stream.Builder<String> builder = dopler.toSMTStream();
        checkForFalseOptionalDecisions(dopler,builder);

    }

    /**
     * Reports dead decisions: decisions that are not taken in any configuration,
     * i.e. the model is unsat once DECISION_n_TAKEN_POST is asserted to be true.
     * Prints one line "Dead Decision: DECISION_n_TAKEN_POST (displayId)" per dead decision.
     */
    public static void checkForDeadDecisions(final Dopler dopler) {
        try {
            if (!checkSat(dopler.toSMTStream())) {
                System.out.println("Void DM");
                return;
            }
            for (final IDecision<?> decision : dopler.getDecisions()) {
                final String taken = decision.toStringConstforSMT() + "_TAKEN_POST";
                final Stream.Builder<String> builder = dopler.toSMTStream();
                builder.add("(assert (= " + taken + " true))");
                if (!checkSat(builder)) {
                    System.out.println("Dead Decision: " + taken + " (" + decision.getDisplayId() + ")");
                }
            }
        } catch (final Exception e) {
            throw new RuntimeException("Dead decision analysis failed: no sat/unsat answer from the solver", e);
        }
    }

    public static void checkForDeadDecisionValues(final Dopler dopler) {
        Stream.Builder<String> builder = dopler.toSMTStream();
        checkForDeadDecision(dopler,builder);
    }

    private static void checkForFalseOptionalDecisions(final Dopler doplerModel, Stream.Builder<String> builder){
        builder.add("(check-sat)");
        builder.add("(get-model)");


        final Stream<String> stream = builder.build();
        final Scanner scanner = satSolver(stream,true);
        final java.util.Map<String, Boolean> takeable = new java.util.HashMap<>(); // dopler-eval patch


        while (true) {
            builder = doplerModel.toSMTStream();
            assert scanner != null;
            if (!scanner.hasNextLine()) break;

            final String line = scanner.nextLine();
            if (line.equals("unsat")) {
                System.out.println("Void DM");
                return;
            } else if(line.contains("(define-fun END")){
                String[] newLine = line.split("\\s+");
                scanner.nextLine();
                builder.add("(assert (= " + newLine[2]+ " " + "false" + "))");
                // dopler-eval patch: a value is false-optional if it must be chosen whenever its decision is taken
                // (same semantics as the current SMT, ILP and CSP checkers); without this, any decision that may
                // stay untaken hides its false-optional values. Values of decisions that can never be taken (dead
                // decisions) are skipped, as the current checkers do, instead of being reported vacuously.
                final java.util.regex.Matcher takenMatcher =
                        java.util.regex.Pattern.compile("^END_(DECISION_\\d+)").matcher(newLine[2]);
                if (takenMatcher.find()) {
                    final String taken = takenMatcher.group(1) + "_TAKEN_POST";
                    Boolean canBeTaken = takeable.get(taken);
                    if (canBeTaken == null) {
                        final Stream.Builder<String> takenBuilder = doplerModel.toSMTStream();
                        takenBuilder.add("(assert (= " + taken + " true))");
                        takenBuilder.add("(check-sat)");
                        canBeTaken = Boolean.FALSE;
                        final Scanner takenScanner = satSolver(takenBuilder.build(), true);
                        while (takenScanner.hasNextLine()) {
                            final String takenLine = takenScanner.nextLine();
                            if (takenLine.equals("sat") || takenLine.equals("unsat")) {
                                canBeTaken = takenLine.equals("sat");
                                break;
                            }
                        }
                        takeable.put(taken, canBeTaken);
                    }
                    if (!canBeTaken) {
                        continue;
                    }
                    builder.add("(assert (= " + taken + " true))");
                }
                builder.add("(check-sat)");
                builder.add("(get-model)");
                final Stream<String> deadDecisionStream = builder.build();
                final Scanner scannerDeadDecision = satSolver(deadDecisionStream,true);
                while (scannerDeadDecision.hasNextLine()) {
                    final String deadDecisionLine = scannerDeadDecision.nextLine();
                    //System.out.println(deadDecisionLine);
                    if (deadDecisionLine.equals("unsat")) {
                        System.out.println("False Optional Decision Value: " + newLine[2]);
                        break;
                    } else if (deadDecisionLine.equals("sat")) {
                        break;
                    }

                }

            }
        }


    }

    private static void checkForDeadDecision(final Dopler doplerModel, Stream.Builder<String> builder){
        builder.add("(check-sat)");
        builder.add("(get-model)");


        final Stream<String> stream = builder.build();

        final Scanner scanner = satSolver(stream,true);

        System.out.println(scanner.hasNextLine());

        while (true) {
            builder = doplerModel.toSMTStream();
            assert scanner != null;
            if (!scanner.hasNextLine()) break;

            final String line = scanner.nextLine();
            if (line.equals("unsat")) {
                System.out.println("Void DM");
                return;
            } else if(line.contains("(define-fun END")){
                String[] newLine = line.split("\\s+");
                scanner.nextLine();
                //System.out.println("Check for Feature: " +  newLine[2]);
                builder.add("(assert (= " + newLine[2]+ " " + "true" + "))");
                builder.add("(check-sat)");
                builder.add("(get-model)");
                final Stream<String> deadDecisionStream = builder.build();

                final Scanner scannerDeadDecision = satSolver(deadDecisionStream,true);
                while (scannerDeadDecision.hasNextLine()) {
                    final String deadDecisionLine = scannerDeadDecision.nextLine();
                    //System.out.println(deadDecisionLine);
                    if (deadDecisionLine.equals("unsat")) {
                        System.out.println("Dead Decision Value: " + newLine[2]);
                        break;
                    } else if (deadDecisionLine.equals("sat")) {

                    }


                }

            }
        }


    }


    private static int getAmountOfConfigsUVLSMT(final String encoding, Stream.Builder<String> builder) {
    int amount = 0;
        String asserts = "";


        do {
            builder.add(asserts);
            //builder.add("(minimize (+ (ite DECISION_0_TAKEN_POST 1 0) (ite DECISION_1_TAKEN_POST 1 0) ) )")
            builder.add("(check-sat)");
            builder.add("(get-model)");

            final Stream<String> stream = builder.build();
            final Scanner scanner = satSolver(stream,true);
            builder = Stream.builder();
            builder.add(encoding);

            while (scanner.hasNextLine()) {

                final String line = scanner.nextLine();
                if (line.equals("unsat")) {
                    return amount;
                }
                if (line.equals("sat")) {

                    asserts += "(assert (not (and";
                    amount++;
                    System.out.println(amount);

                } else if (line.equals(" ")) {

                } else if(line.contains("(define-fun")){
                    String[] newLine = line.split("\\s+");
                    String nextLine = scanner.nextLine();
                    String[] value = nextLine.split("\\)");
                    //System.out.println(newLine[2]);
                    asserts += "(= " + newLine[2]+ " " + value[0] + ")";
                }
            }
            asserts += ")))";
        } while (true);

    }



    private static int getAmountOfConfigs(final Dopler dopler, Stream.Builder<String> builder) {
    int amount = 0;
        String asserts = "";
        // builder.add("(assert (= DECISION_2_TAKEN_POST true))");
        // builder.add("(assert (= DECISION_0_TAKEN_POST true))");
        // builder.add("(assert (= DECISION_1_TAKEN_POST true))");
        do {
            builder.add(asserts);
            //builder.add("(minimize (+ (ite DECISION_0_TAKEN_POST 1 0) (ite DECISION_1_TAKEN_POST 1 0) ) )");
            builder.add("(check-sat)");

            dopler.createGetValueOFEndConstants(builder);
            final Stream<String> stream = builder.build();
            final Scanner scanner = satSolver(stream,true);
            builder = dopler.toSMTStream();

            while (scanner.hasNextLine()) {
                final String line = scanner.nextLine();
                if (line.equals("unsat")) {
                    return amount;
                }
                if (line.equals("sat")) {

                    asserts += "(assert (not (and";
                    amount++;

                } else if (line.equals(" ")) {

                } else {
                    //System.out.println(line);
                    final String[] result = line.split("[\\(\\)]");

                    if (result.length == 3) {

                        if (!result[2].contains("DECISION")) {
                            asserts += "(= " + result[1] + " (" + result[2] + "))";
                        } else {
                            asserts += "(= " + result[2] + ")";
                        }

                    } else if (result.length == 4) {
                        asserts += "(= " + result[1] + " (" + result[2] + "(" + result[3] + ")))";
                    } else {
                        asserts += "(= " + result[1] + ")";
                    }
                }
            }
            asserts += ")))";

            //System.out.println(amount);
        } while (true);

    }

    /**
     * Starts a Process of the local Z3 Solver and feeds him the SMT Encoding Stream
     *
     * @param stream SMT Encoding
     * @return Output of the Solver
     */
    public static Scanner satSolver(final Stream<String> stream, boolean smt2) {
        final String[] command;

        File file = new File("encoding.smt2");



        try {
           final BufferedWriter writer = new BufferedWriter(new FileWriter(file));
           String input = stream.collect(Collectors.joining("\n"));
           writer.write(input);
           writer.close();
//           stream.forEach(a -> {
//                try {
//                    System.out.println(a);
//                    writer.write(a);
//                } catch (IOException e) {
//                    throw new RuntimeException(e);
//                }
//
//           });
        } catch (IOException e) {
            throw new RuntimeException(e);
        }




        if (smt2) {
            command = new String[]{z3Executable, "-smt2", "encoding.smt2"};
        } else {
            command = new String[]{z3Executable};
        }


        final ProcessBuilder processBuilder = new ProcessBuilder(command);
        processBuilder.redirectErrorStream(true);
        Process process;
        try {
            process = processBuilder.start();


            final BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()));

//            String line;
//            while ((line = reader.readLine()) != null) {
//                System.out.println(line);
//            }

//
//            int exitCode = process.waitFor();
//            if (exitCode != 0) {
//                System.out.println("Z3 exited with code: " + exitCode);
//
//            }

            return new Scanner(reader);


        } catch (final IOException e1) {
            // TODO Auto-generated catch block
            e1.printStackTrace();
//        } catch (InterruptedException e) {
//            throw new RuntimeException(e);
        }
        return null;
    }
}
