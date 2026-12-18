package registration;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Coverage for the thin CLI. Exit-free command paths run in-process (with
 * stdout captured); {@code System.exit(2)} argument-error paths run in a real
 * subprocess so the test JVM survives.
 */
class RegistrationCliTest {

    private static String captureStdout(String[] args) {
        PrintStream original = System.out;
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        try (PrintStream replacement = new PrintStream(buffer, true, StandardCharsets.UTF_8)) {
            System.setOut(replacement);
            RegistrationCli.main(args);
        } finally {
            System.setOut(original);
        }
        return buffer.toString(StandardCharsets.UTF_8);
    }

    private record CliProcessResult(int exitCode, String output) {
    }

    /**
     * Runs the CLI in a real subprocess and returns its exit code and merged
     * output. Output is redirected to a temp file and read only AFTER the
     * bounded wait, so a hung child that never closes stdout cannot block the
     * test indefinitely (the timeout fires first and the partial output is
     * preserved for diagnostics).
     */
    private static CliProcessResult runCliInSubprocess(String... argv) throws Exception {
        String mainClasses = Path.of(
                RegistrationCli.class.getProtectionDomain().getCodeSource().getLocation().toURI())
                .toString();
        String javaBin = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        List<String> command = new ArrayList<>(List.of(javaBin, "-cp", mainClasses,
                "registration.RegistrationCli"));
        command.addAll(List.of(argv));
        Path outputFile = Files.createTempFile("registration-cli-", ".out");
        try {
            Process process = new ProcessBuilder(command)
                    .redirectOutput(outputFile.toFile()) // bounded: no stream read before the wait
                    .redirectErrorStream(true)           // usage goes to stderr; merge it
                    .start();
            if (!process.waitFor(30, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                String partial = Files.readString(outputFile, StandardCharsets.UTF_8);
                fail("subprocess timed out on " + String.join(" ", argv)
                        + "; partial output: " + partial);
            }
            String output = Files.readString(outputFile, StandardCharsets.UTF_8);
            return new CliProcessResult(process.exitValue(), output);
        } finally {
            Files.deleteIfExists(outputFile);
        }
    }

    private static void assertUsageExit2(String... argv) throws Exception {
        CliProcessResult result = runCliInSubprocess(argv);
        assertEquals(2, result.exitCode(),
                "arity/usage error must exit 2 for [" + String.join(" ", argv)
                        + "]; output: " + result.output());
        assertTrue(result.output().contains("usage:"),
                "usage printed; output: " + result.output());
    }

    @Test
    void demoPrintsTheFullEnrollmentPromotionFlow() {
        String out = captureStdout(new String[] {"demo"});

        // Original happy-path assertions (unchanged, all still present).
        assertTrue(out.contains("enroll CARA  -> WAITLISTED"), "waitlist path shown");
        assertTrue(out.contains("enroll ASHA  -> ALREADY_ENROLLED"), "duplicate path shown");
        assertTrue(out.contains("DROPPED_AND_PROMOTED(CARA)"), "FIFO promotion shown");
        assertTrue(out.contains("NOT_ENROLLED"), "repeated drop shown");
        assertTrue(out.contains("WAITLIST_CANCELLED"), "cancellation shown");
        assertTrue(out.contains("enrolledLearners=[BEN, CARA]"), "state after first promotion");
        assertTrue(out.contains("waitlistedLearners=[]"), "queue drained after skip-and-remove");

        // Scenarios demonstrated since Activity 12 (demo-coverage enhancement).
        assertTrue(out.contains("enroll FRANK -> WAITLISTED"), "queue filled to four");
        assertTrue(out.contains("enroll DAN   -> ALREADY_WAITLISTED"),
                "duplicate waitlist join is idempotent");
        assertTrue(out.contains("waitlistedLearners=[DAN, FRANK]"),
                "mid-queue cancellation keeps relative order");
        assertTrue(out.contains("enroll ELI   -> PREREQUISITE_NOT_MET"),
                "ineligible request rejected while full (and again over the open seat)");
        assertTrue(out.contains("DROPPED_AND_PROMOTED(FRANK)"),
                "ineligible head removed, next eligible learner promoted");
        assertTrue(out.contains("drop CARA    -> DROPPED"), "no eligible candidate to promote");
        assertTrue(out.contains("availableSeats -> 1"), "freed seat stays vacant");
        assertTrue(out.contains("enroll \"   \" -> INVALID_REQUEST"), "blank learner ID rejected");
        assertTrue(out.contains("enroll CARA  -> ENROLLED"), "re-enrolment after a successful drop");

        // Scenarios demonstrated since Activity 14 (demo tail: normalization +
        // re-enrolment into the waitlist).
        assertTrue(out.contains("enroll \"  CARA  \" -> ALREADY_ENROLLED"),
                "whitespace-padded ID normalizes to the same learner");
        assertTrue(out.contains("enroll ASHA  -> WAITLISTED   (re-enrolment while full"),
                "dropped learner re-joining a full offering queues, not enrolls");

        // Scenario demonstrated since Activity 15 (second promotion outcome).
        assertTrue(out.contains("registry     -> ASHA's ALG101 completion revoked while queued"),
                "eligibility lapse shown for a queued learner a second time");
        assertTrue(out.contains("drop FRANK   -> DROPPED   (ineligible head removed, nobody eligible)"),
                "walked non-empty queue ends in vacancy, not promotion");
        assertTrue(out.contains("final state  -> EnrollmentSnapshot[offeringId=CS101-2026, "
                        + "capacity=2, enrolledLearners=[CARA], waitlistedLearners=[]]"),
                "seat deliberately unused, ineligible head removed permanently");
    }

    @Test
    void statusPrintsAFreshOfferingSnapshot() {
        // `status` runs against a new, unseeded service instance.
        String out = captureStdout(new String[] {"status"});
        assertTrue(out.contains("EnrollmentSnapshot[offeringId=CS101-2026, capacity=2, "
                + "enrolledLearners=[], waitlistedLearners=[]]"), out);
    }

    @Test
    void enrollCommandReportsOutcomeAgainstTheSeededOffering() {
        // Seeded offering is full (ASHA, BEN), so a new learner is waitlisted.
        String out = captureStdout(new String[] {"enroll", "CARA"});
        assertTrue(out.contains("result=WAITLISTED"), out);
        assertTrue(out.contains("waitlistedLearners=[CARA]"), out);
    }

    @Test
    void dropCommandReportsTheSeededEnrollmentDrop() {
        // No one is queued in the seeded offering, so the drop has no promotion.
        String out = captureStdout(new String[] {"drop", "ASHA"});
        assertTrue(out.contains("result=DROPPED"), out);
        assertTrue(out.contains("enrolledLearners=[BEN]"), out);
    }

    @Test
    void unknownCommandExitsWithCodeTwoInSubprocess() throws Exception {
        // System.exit paths cannot be tested in-process (it would kill the
        // test JVM) and SecurityManager is deprecated — so run the CLI in a
        // real subprocess and assert the exit code.
        assertUsageExit2("bogus");
    }

    @Test
    void missingArgumentExitsWithCodeTwoInSubprocess() throws Exception {
        assertUsageExit2("enroll"); // learnerId missing
    }

    @Test
    void surplusArgumentsForDemoExitWithCodeTwoInSubprocess() throws Exception {
        // Every command takes an exact argument count; `demo extra` must not
        // silently run the demo.
        assertUsageExit2("demo", "extra");
    }

    @Test
    void surplusArgumentsForStatusExitWithCodeTwoInSubprocess() throws Exception {
        assertUsageExit2("status", "extra");
    }

    @Test
    void surplusArgumentsForEnrollExitWithCodeTwoInSubprocess() throws Exception {
        assertUsageExit2("enroll", "CARA", "extra");
    }
}
