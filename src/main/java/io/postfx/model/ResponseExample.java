package io.postfx.model;

import com.fasterxml.jackson.annotation.JsonIgnore;

import java.util.ArrayList;
import java.util.List;

/**
 * A saved response of a request (Postman "example"): documents what the API answers, shown in test documents and
 * kept in collections, Postman and PostFX files.
 */
public class ResponseExample {
    public String id = Ids.newId();
    public String name = "";
    public int status = 200;
    public String statusText = "";
    public List<KeyValue> headers = new ArrayList<>();
    public String body = "";

    public ResponseExample() {}

    public ResponseExample(String name, int status, String statusText, String body) {
        this.name = name;
        this.status = status;
        this.statusText = statusText == null ? "" : statusText;
        this.body = body == null ? "" : body;
    }

    /** The Content-Type header, without parameters; empty when there is none. */
    @JsonIgnore
    public String contentType() {
        for (KeyValue h : headers) {
            if (h.key != null && h.key.equalsIgnoreCase("Content-Type") && h.value != null) {
                return h.value.replaceFirst(";.*$", "").strip().toLowerCase();
            }
        }
        return "";
    }

    /** "201 Created". */
    @JsonIgnore
    public String statusLine() {
        return status + (statusText == null || statusText.isBlank() ? "" : " " + statusText);
    }

    @Override
    public String toString() {
        return name == null || name.isBlank() ? statusLine() : name;
    }
}
