package org.json;

/** Minimal pure-Java stub of {@link org.json.JSONException} for JVM unit tests. */
public class JSONException extends Exception {
    public JSONException(String message) {
        super(message);
    }

    public JSONException(Throwable cause) {
        super(cause);
    }
}
