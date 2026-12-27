package dev.looksfine.habits.apps;

import dev.looksfine.habits.apps.clinic.ClinicApp;
import dev.looksfine.habits.apps.payments.PaymentsApp;

import java.util.List;

/** The sample apps. Payments is the default everywhere, so everything that predates the second app still works. */
public final class Apps {

    public static final String DEFAULT = "payments";

    private static final List<SampleApp<?>> ALL = List.of(new PaymentsApp(), new ClinicApp());

    private Apps() {
    }

    public static List<SampleApp<?>> all() {
        return ALL;
    }

    public static SampleApp<?> get(String id) {
        String wanted = id == null || id.isBlank() ? DEFAULT : id;
        return ALL.stream().filter(app -> app.id().equals(wanted)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("No sample app called \"" + wanted + "\". Apps: "
                        + ALL.stream().map(SampleApp::id).toList()));
    }

    public static SampleApp<?> payments() {
        return get(DEFAULT);
    }
}
