package es.upm.eunomia.catalog.common;

import java.util.concurrent.ThreadFactory;

/** Threads for the extensions' background work: named after it and never keeping the runtime alive. */
public final class DaemonThreads {

    private DaemonThreads() {
    }

    public static ThreadFactory named(String name) {
        return runnable -> {
            var thread = new Thread(runnable, name);
            thread.setDaemon(true);
            return thread;
        };
    }
}
