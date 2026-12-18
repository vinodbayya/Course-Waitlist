package registration;

/**
 * Thin command-line front end over {@link EnrollmentService}. No web layer —
 * this exists so the slice is demonstrably runnable and reviewable.
 *
 * <p>Usage:</p>
 * <pre>
 *   java registration.RegistrationCli demo
 *   java registration.RegistrationCli enroll &lt;learnerId&gt;
 *   java registration.RegistrationCli drop &lt;learnerId&gt;
 *   java registration.RegistrationCli status
 * </pre>
 *
 * <p>The one-shot commands operate on a fresh two-seat offering each run
 * (CS101, prerequisite ALG101); the {@code demo} command runs the scripted
 * scenario end to end.</p>
 */
public final class RegistrationCli {

    static final String OFFERING_ID = "CS101-2026";
    static final int DEMO_CAPACITY = 2;
    static final String PREREQUISITE = "ALG101";

    private RegistrationCli() {
    }

    public static void main(String[] args) {
        if (args.length == 0) {
            printUsage();
            System.exit(2);
        }
        switch (args[0]) {
            case "demo" -> {
                requireExactArity(args, 1);
                runDemo();
            }
            case "enroll" -> runSingle(args, Command.ENROLL);
            case "drop" -> runSingle(args, Command.DROP);
            case "status" -> {
                requireExactArity(args, 1);
                EnrollmentService service = newService();
                System.out.println(service.snapshot());
            }
            default -> {
                printUsage();
                System.exit(2);
            }
        }
    }

    private enum Command { ENROLL, DROP }

    /**
     * Every command takes an exact argument count — surplus arguments are an
     * error too, not silently ignored. Usage goes to stderr; exit code 2.
     */
    private static void requireExactArity(String[] args, int expected) {
        if (args.length != expected) {
            printUsage();
            System.exit(2);
        }
    }

    private static void runSingle(String[] args, Command command) {
        requireExactArity(args, 2);
        EnrollmentService service = newService();
        // Seed the offering so single-shot commands show meaningful state.
        service.enroll("ASHA");
        service.enroll("BEN");
        EnrollmentResult result = command == Command.ENROLL
                ? service.enroll(args[1])
                : service.drop(args[1]);
        System.out.println("result=" + result);
        System.out.println(service.snapshot());
    }

    private static void runDemo() {
        System.out.println("== Demo: two-seat offering, waitlist, FIFO promotion, eligibility, cancellation ==");
        // The demo owns the registry so it can change eligibility mid-scenario
        // (a queued learner lapses) — EVA and FRANK also hold the prerequisite;
        // ELI deliberately has no completion record.
        InMemoryPrerequisiteRegistry registry = newRegistry();
        registry.recordCompletion("EVA", PREREQUISITE);
        registry.recordCompletion("FRANK", PREREQUISITE);
        EnrollmentService service = new EnrollmentService(newOffering(), registry);

        // 1-2. Fill both seats, then the queue in FIFO order.
        System.out.println("enroll ASHA  -> " + service.enroll("ASHA"));
        System.out.println("enroll BEN   -> " + service.enroll("BEN"));
        System.out.println("enroll CARA  -> " + service.enroll("CARA") + "   (offering full)");
        System.out.println("enroll DAN   -> " + service.enroll("DAN") + "   (queue: CARA, DAN)");
        System.out.println("enroll EVA   -> " + service.enroll("EVA") + "   (queue: CARA, DAN, EVA)");
        System.out.println("enroll FRANK -> " + service.enroll("FRANK") + "   (queue: CARA, DAN, EVA, FRANK)");
        System.out.println("state        -> " + service.snapshot());

        // 3. A duplicate request for an active enrollment changes nothing.
        System.out.println("enroll ASHA  -> " + service.enroll("ASHA") + "   (duplicate, no change)");
        System.out.println("state        -> " + service.snapshot());

        // 4. A drop frees one seat and promotes the head of the queue.
        System.out.println("drop ASHA    -> " + service.drop("ASHA") + "   (CARA promoted, queue order kept)");
        System.out.println("state        -> " + service.snapshot());

        // 5-6. Repeated drop and duplicate waitlist join are no-ops.
        System.out.println("drop ASHA    -> " + service.drop("ASHA") + "   (repeated drop, no change)");
        System.out.println("enroll DAN   -> " + service.enroll("DAN") + "   (duplicate queue join, no change)");

        // 7. Cancelling a mid-queue entry keeps everyone else's relative order.
        System.out.println("drop EVA     -> " + service.drop("EVA") + "   (mid-queue cancellation)");
        System.out.println("state        -> " + service.snapshot());

        // 8. Eligibility is checked before capacity: an ineligible learner is
        // never queued, even while the offering is full.
        System.out.println("enroll ELI   -> " + service.enroll("ELI") + "   (no completion, not queued)");

        // 9. The registry changes under the queue: DAN lapses while queued.
        registry.removeCompletion("DAN", PREREQUISITE);
        System.out.println("registry     -> DAN's ALG101 completion revoked while queued");

        // 10. Promotion revalidates eligibility: the ineligible head is
        // removed permanently and the next eligible learner is promoted.
        System.out.println("drop BEN     -> " + service.drop("BEN") + "   (DAN removed, FRANK promoted)");
        System.out.println("state        -> " + service.snapshot());

        // 11. With nobody eligible left, the seat stays vacant.
        System.out.println("drop CARA    -> " + service.drop("CARA") + "   (queue empty)");
        System.out.println("availableSeats -> " + service.snapshot().availableSeats());
        System.out.println("state        -> " + service.snapshot());

        // 12. The open seat is not handed to an ineligible learner.
        System.out.println("enroll ELI   -> " + service.enroll("ELI") + "   (seat stays vacant)");

        // 13. Blank learner IDs are rejected without mutating state.
        System.out.println("enroll \"   \" -> " + service.enroll("   ") + "   (blank ID)");

        // 14. A dropped learner may re-enroll and takes the vacant seat.
        System.out.println("enroll CARA  -> " + service.enroll("CARA") + "   (re-enrolment after drop)");

        // 15. IDs are whitespace-normalized: a padded duplicate resolves to
        // the same learner (contrast with the blank ID in step 13).
        System.out.println("enroll \"  CARA  \" -> " + service.enroll("  CARA  ")
                + "   (padded duplicate, same learner)");

        // 16. Re-enrolment is not seat-only: with the offering full again, a
        // dropped learner re-joining queues like any other request.
        System.out.println("enroll ASHA  -> " + service.enroll("ASHA")
                + "   (re-enrolment while full -> queues)");

        // 17-18. The second promotion outcome: every queued learner is
        // ineligible, so the walk removes the head permanently and the seat
        // stays vacant — capacity is deliberately left unused.
        registry.removeCompletion("ASHA", PREREQUISITE);
        System.out.println("registry     -> ASHA's ALG101 completion revoked while queued");
        System.out.println("drop FRANK   -> " + service.drop("FRANK")
                + "   (ineligible head removed, nobody eligible)");
        System.out.println("availableSeats -> " + service.snapshot().availableSeats());
        System.out.println("final state  -> " + service.snapshot());
    }

    private static EnrollmentService newService() {
        return new EnrollmentService(newOffering(), newRegistry());
    }

    private static CourseOffering newOffering() {
        return new CourseOffering(OFFERING_ID, DEMO_CAPACITY, java.util.Set.of(PREREQUISITE));
    }

    private static InMemoryPrerequisiteRegistry newRegistry() {
        InMemoryPrerequisiteRegistry registry = new InMemoryPrerequisiteRegistry();
        registry.recordCompletion("ASHA", PREREQUISITE);
        registry.recordCompletion("BEN", PREREQUISITE);
        registry.recordCompletion("CARA", PREREQUISITE);
        registry.recordCompletion("DAN", PREREQUISITE);
        return registry;
    }

    private static void printUsage() {
        System.err.println("""
                usage:
                  registration.RegistrationCli demo
                  registration.RegistrationCli enroll <learnerId>
                  registration.RegistrationCli drop <learnerId>
                  registration.RegistrationCli status""");
    }
}
