package registration;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Smoke coverage for the thin CLI. Only the exit-free command paths are
 * tested here — argument-error paths call {@code System.exit(2)} and would
 * terminate the test JVM.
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
}
