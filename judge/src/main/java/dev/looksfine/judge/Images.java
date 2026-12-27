package dev.looksfine.judge;

/** Image names. Built by "./looksfine setup". */
public final class Images {

    /** One app's build sandbox: Maven and every dependency of that app, baked in (docker/app-build.Dockerfile). */
    static String build(String app) {
        return "looksfine/" + app + "-build:local";
    }

    /** Runs whichever app was built: the jar arrives as /app/app.jar. */
    static final String RUNTIME = "looksfine/app-runtime:local";
    static final String CHECKER = "looksfine/checker:local";
    static final String POSTGRES = "postgres:18-alpine";
    public static final String SEMGREP = "looksfine/semgrep:local";
    public static final String SPOTBUGS = "looksfine/spotbugs:local";

    private Images() {
    }
}
