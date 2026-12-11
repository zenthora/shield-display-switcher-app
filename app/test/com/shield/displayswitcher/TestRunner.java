package com.shield.displayswitcher;

/** Minimal zero-dependency JVM unit test runner. */
public final class TestRunner {
    private TestRunner() {}

    public static void main(String[] args) throws Exception {
        boolean assertionsEnabled = false;
        assert assertionsEnabled = true;
        if (!assertionsEnabled) {
            throw new IllegalStateException("Run TestRunner with JVM assertions enabled (-ea).");
        }

        runSuite("AutoRevertStateTest", AutoRevertStateTest::runAll);
        runSuite("DisplayModeHelperTest", DisplayModeHelperTest::runAll);
        runSuite("DisplayModeRuleTest", DisplayModeRuleTest::runAll);
        runSuite("ForegroundRuleControllerTest", ForegroundRuleControllerTest::runAll);
        runSuite("UsageAppWatcherTest", UsageAppWatcherTest::runAll);

        System.out.println("ALL UNIT TESTS PASSED");
    }

    @FunctionalInterface
    private interface TestSuite {
        void run() throws Exception;
    }

    private static void runSuite(String name, TestSuite suite) throws Exception {
        System.out.print("Running " + name + "... ");
        suite.run();
        System.out.println("PASSED");
    }
}
