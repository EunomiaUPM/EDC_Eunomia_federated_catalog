package es.upm.eunomia.catalog.gnap.httpsig;

import org.eclipse.edc.spi.result.Result;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One member of a {@code Signature-Input} header: the covered components, the parameters, and the {@code value} as
 * sent, which is itself signed. Only the subset of structured fields (RFC 8941) that GNAP signatures use is read.
 */
record SignatureInput(List<String> components, Map<String, String> parameters, String value) {

    /** Reads {@code ("a" "b");created=1;...}. */
    static Result<SignatureInput> parse(String value) {
        var close = value.indexOf(')');
        if (!value.startsWith("(") || close < 0) {
            return Result.failure("malformed signature-input");
        }
        var components = new ArrayList<String>();
        for (var item : value.substring(1, close).trim().split(" +")) {
            if (item.isEmpty()) {
                continue;
            }
            if (!isQuoted(item)) {
                return Result.failure("component parameters are not supported");
            }
            components.add(unquote(item));
        }
        return Result.success(new SignatureInput(components, parameters(value.substring(close + 1)), value));
    }

    boolean covers(String component) {
        return components.contains(component);
    }

    /** The members of a structured-field dictionary, values as written; commas inside quotes or lists are kept. */
    static Map<String, String> members(String dictionary) {
        var members = new LinkedHashMap<String, String>();
        if (dictionary == null) {
            return members;
        }
        var depth = 0;
        var quoted = false;
        var start = 0;
        for (var i = 0; i <= dictionary.length(); i++) {
            var c = i < dictionary.length() ? dictionary.charAt(i) : ',';
            if (c == '"' && (i == 0 || dictionary.charAt(i - 1) != '\\')) {
                quoted = !quoted;
            } else if (!quoted && c == '(') {
                depth++;
            } else if (!quoted && c == ')') {
                depth--;
            } else if (!quoted && depth == 0 && c == ',') {
                var member = dictionary.substring(start, i).strip();
                var equals = member.indexOf('=');
                if (equals > 0) {
                    members.put(member.substring(0, equals), member.substring(equals + 1));
                }
                start = i + 1;
            }
        }
        return members;
    }

    private static Map<String, String> parameters(String text) {
        var parameters = new LinkedHashMap<String, String>();
        for (var parameter : text.split(";")) {
            var equals = parameter.indexOf('=');
            if (equals > 0) {
                var value = parameter.substring(equals + 1).strip();
                parameters.put(parameter.substring(0, equals).strip(), isQuoted(value) ? unquote(value) : value);
            }
        }
        return parameters;
    }

    private static boolean isQuoted(String text) {
        return text.length() >= 2 && text.startsWith("\"") && text.endsWith("\"");
    }

    private static String unquote(String text) {
        return text.substring(1, text.length() - 1);
    }
}
