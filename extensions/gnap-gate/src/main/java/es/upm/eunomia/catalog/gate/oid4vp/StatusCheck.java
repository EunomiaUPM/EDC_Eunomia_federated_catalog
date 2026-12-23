package es.upm.eunomia.catalog.gate.oid4vp;

/**
 * What a status list says of a credential. {@code detail} says what is wrong, null when nothing is. A list that cannot
 * be read or trusted says nothing ({@link Outcome#UNKNOWN}), which is not the same as a lost credential.
 */
public record StatusCheck(Outcome outcome, String detail) {

    public enum Outcome { VALID, REVOKED, SUSPENDED, UNKNOWN }

    public static final StatusCheck VALID = new StatusCheck(Outcome.VALID, null);
    public static final StatusCheck REVOKED = new StatusCheck(Outcome.REVOKED, "revoked");
    public static final StatusCheck SUSPENDED = new StatusCheck(Outcome.SUSPENDED, "suspended");

    public static StatusCheck unknown(String detail) {
        return new StatusCheck(Outcome.UNKNOWN, detail);
    }

    public boolean valid() {
        return outcome == Outcome.VALID;
    }

    /** Whether the issuer took the credential back, for good or for now. */
    public boolean lost() {
        return outcome == Outcome.REVOKED || outcome == Outcome.SUSPENDED;
    }
}
