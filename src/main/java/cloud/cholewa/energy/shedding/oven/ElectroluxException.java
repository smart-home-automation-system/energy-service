package cloud.cholewa.energy.shedding.oven;

//A failed call to the Electrolux cloud (HAS-563), by kind - never with the body of the answer or a token.
//REFUSED - the refresh token was not taken (401 or 403 for a refresh): the oven cannot be read until the owner takes
//a new token; UNAUTHORIZED - the access token was not taken for a read (401); TOO_MANY - the quota (429); FAILED -
//anything else: no answer, an error status, an answer that is not the model
public class ElectroluxException extends RuntimeException {

    public enum Kind { REFUSED, UNAUTHORIZED, TOO_MANY, FAILED }

    private final Kind kind;

    public ElectroluxException(final Kind kind, final String message) {
        super(message, null, false, false);
        this.kind = kind;
    }

    public Kind kind() {
        return kind;
    }

    public boolean is(final Kind other) {
        return kind == other;
    }
}
