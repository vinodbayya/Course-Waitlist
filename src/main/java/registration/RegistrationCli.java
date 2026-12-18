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
        System.out.println("== Demo: two-seat offering, waitlist, drop, FIFO promotion ==");
        EnrollmentService service = newService();

        System.out.println("enroll ASHA  -> " + service.enroll("ASHA"));
        System.out.println("enroll BEN   -> " + service.enroll("BEN"));
        System.out.println("enroll CARA  -> " + service.enroll("CARA") + "   (offering full)");
        System.out.println("enroll DAN   -> " + service.enroll("DAN") + "   (queue: CARA, DAN)");
        System.out.println("state        -> " + service.snapshot());

        System.out.println("enroll ASHA  -> " + service.enroll("ASHA") + "   (duplicate, no change)");
        System.out.println("state        -> " + service.snapshot());

        EnrollmentResult drop = service.drop("ASHA");
        System.out.println("drop ASHA    -> " + drop + "   (CARA promoted, DAN keeps order)");
        System.out.println("state        -> " + service.snapshot());

        System.out.println("drop ASHA    -> " + service.drop("ASHA") + "   (repeated drop, no change)");
        System.out.println("drop DAN     -> " + service.drop("DAN") + "   (cancels waitlist entry)");
        System.out.println("final state  -> " + service.snapshot());
    }

    private static EnrollmentService newService() {
        InMemoryPrerequisiteRegistry registry = new InMemoryPrerequisiteRegistry();
        registry.recordCompletion("ASHA", PREREQUISITE);
        registry.recordCompletion("BEN", PREREQUISITE);
        registry.recordCompletion("CARA", PREREQUISITE);
        registry.recordCompletion("DAN", PREREQUISITE);
        CourseOffering offering = new CourseOffering(OFFERING_ID, DEMO_CAPACITY, java.util.Set.of(PREREQUISITE));
        return new EnrollmentService(offering, registry);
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
