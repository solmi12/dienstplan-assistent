package de.dienstplan.devdata;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

/**
 * Writes the fake plan files (standard layout). From backend/:
 * <pre>
 *   ./mvnw test-compile exec:java                                   # December 2026, seed 42
 *   ./mvnw test-compile exec:java -Dexec.args="2027-01 7"           # other month / seed
 *   ./mvnw test-compile exec:java -Dexec.args="2027-01 7 /some/dir" # other output folder
 * </pre>
 * Output (default target/fake-data/): a clean plan, a plan with known errors, and the error list.
 */
public final class FakeDataMain {

    public static void main(String[] args) throws IOException {
        YearMonth month = args.length > 0 ? YearMonth.parse(args[0]) : YearMonth.of(2026, 12);
        long seed = args.length > 1 ? Long.parseLong(args[1]) : 42;
        Path dir = Path.of(args.length > 2 ? args[2] : "target/fake-data");

        FakePlan clean = FakeDataGenerator.generate(month, seed);
        ErrorInjector.Result withErrors = ErrorInjector.inject(clean);

        String base = "fake-plan-" + month;
        Path cleanFile = dir.resolve(base + ".xlsx");
        Path errorFile = dir.resolve(base + "-mit-fehlern.xlsx");
        Path errorList = dir.resolve(base + "-mit-fehlern.txt");
        StandardLayoutExcelWriter.write(clean, cleanFile);
        StandardLayoutExcelWriter.write(withErrors.plan(), errorFile);

        List<String> lines = new ArrayList<>();
        lines.add("Bekannte Regelverstöße in " + errorFile.getFileName() + " (TESTDATEN, Seed " + seed + "):");
        withErrors.expected().forEach(v -> lines.add("- [" + v.type() + "] " + v.message()));
        Files.write(errorList, lines);

        System.out.println("Fake data for " + month + " (seed " + seed + "), "
                + clean.workers().size() + " workers:");
        System.out.println("  " + cleanFile.toAbsolutePath());
        System.out.println("  " + errorFile.toAbsolutePath());
        System.out.println("  " + errorList.toAbsolutePath());
        lines.forEach(l -> System.out.println("  " + l));
    }

    private FakeDataMain() {
    }
}
