package registration;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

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

    @Test
    void demoPrintsTheFullEnrollmentPromotionFlow() {
        String out = captureStdout(new String[] {"demo"});

        assertTrue(out.contains("enroll CARA  -> WAITLISTED"), "waitlist path shown");
        assertTrue(out.contains("enroll ASHA  -> ALREADY_ENROLLED"), "duplicate path shown");
        assertTrue(out.contains("DROPPED_AND_PROMOTED(CARA)"), "FIFO promotion shown");
        assertTrue(out.contains("NOT_ENROLLED"), "repeated drop shown");
        assertTrue(out.contains("WAITLIST_CANCELLED"), "cancellation shown");
        assertTrue(out.contains("enrolledLearners=[BEN, CARA]"), "final enrolled state");
        assertTrue(out.contains("waitlistedLearners=[]"), "final queue state");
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
        String mainClasses = java.nio.file.Path.of(
                RegistrationCli.class.getProtectionDomain().getCodeSource().getLocation().toURI())
                .toString();
        String javaBin = java.nio.file.Path.of(System.getProperty("java.home"), "bin", "java").toString();

        Process process = new ProcessBuilder(javaBin, "-cp", mainClasses,
                        "registration.RegistrationCli", "bogus")
                .redirectErrorStream(true) // usage goes to stderr; merge it
                .start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue(process.waitFor(30, java.util.concurrent.TimeUnit.SECONDS), "subprocess timed out");

        assertEquals(2, process.exitValue(), "unknown command must exit 2; output: " + output);
        assertTrue(output.contains("usage:"), "usage printed; output: " + output);
    }

    @Test
    void missingArgumentExitsWithCodeTwoInSubprocess() throws Exception {
        String mainClasses = java.nio.file.Path.of(
                RegistrationCli.class.getProtectionDomain().getCodeSource().getLocation().toURI())
                .toString();
        String javaBin = java.nio.file.Path.of(System.getProperty("java.home"), "bin", "java").toString();

        Process process = new ProcessBuilder(javaBin, "-cp", mainClasses,
                        "registration.RegistrationCli", "enroll") // learnerId missing
                .redirectErrorStream(true)
                .start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue(process.waitFor(30, java.util.concurrent.TimeUnit.SECONDS), "subprocess timed out");

        assertEquals(2, process.exitValue(), "arity error must exit 2; output: " + output);
        assertTrue(output.contains("usage:"), "usage printed; output: " + output);
    }
}
