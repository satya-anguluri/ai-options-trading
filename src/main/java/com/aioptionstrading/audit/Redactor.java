package com.aioptionstrading.audit;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.TextNode;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Removes secrets and sensitive identifiers from a payload before it is stored as evidence. Fields
 * whose names look sensitive are replaced whole; strings that look like tokens or long card or
 * account numbers are masked wherever they appear.
 */
public final class Redactor {

    public static final String MASK = "[REDACTED]";

    private static final Pattern SENSITIVE_KEY = Pattern.compile(
            "(?i).*(token|secret|password|passphrase|authorization|api[_-]?key|private[_-]?key|key[_-]?id|credential"
                    + "|account[_-]?number|routing|ssn|social[_-]?security|card[_-]?number|cvv|cookie).*");
    private static final Pattern BEARER = Pattern.compile("(?i)bearer\\s+[A-Za-z0-9._~+/=-]+");
    private static final Pattern PLATFORM_TOKEN = Pattern.compile("aot_[A-Za-z0-9_-]{10,}");
    private static final Pattern LONG_NUMBER = Pattern.compile("(?<![\\d.])\\d{12,19}(?!\\d|\\.\\d)");

    private final ObjectMapper json;

    public Redactor(ObjectMapper json) {
        this.json = json;
    }

    /** The redacted payload, and the paths that were changed. */
    public record Result(JsonNode payload, List<String> redactedPaths) {
        public Result {
            redactedPaths = List.copyOf(redactedPaths);
        }
    }

    public Result redact(Object payload) {
        JsonNode tree = payload instanceof JsonNode n ? n.deepCopy() : json.valueToTree(payload);
        List<String> paths = new ArrayList<>();
        JsonNode out = walk(tree, "$", paths);
        return new Result(out, paths);
    }

    private JsonNode walk(JsonNode node, String path, List<String> paths) {
        if (node == null) {
            return null;
        }
        if (node.isObject()) {
            ObjectNode obj = (ObjectNode) node;
            Iterator<Map.Entry<String, JsonNode>> fields = obj.fields();
            List<Map.Entry<String, JsonNode>> copy = new ArrayList<>();
            fields.forEachRemaining(copy::add);
            for (Map.Entry<String, JsonNode> f : copy) {
                String p = path + "." + f.getKey();
                if (SENSITIVE_KEY.matcher(f.getKey()).matches() && !f.getValue().isNull()) {
                    obj.set(f.getKey(), TextNode.valueOf(MASK));
                    paths.add(p);
                } else {
                    obj.set(f.getKey(), walk(f.getValue(), p, paths));
                }
            }
            return obj;
        }
        if (node.isArray()) {
            ArrayNode arr = (ArrayNode) node;
            for (int i = 0; i < arr.size(); i++) {
                arr.set(i, walk(arr.get(i), path + "[" + i + "]", paths));
            }
            return arr;
        }
        if (node.isTextual()) {
            String text = node.asText();
            String masked = LONG_NUMBER.matcher(PLATFORM_TOKEN.matcher(BEARER.matcher(text).replaceAll(MASK))
                    .replaceAll(MASK)).replaceAll(MASK);
            if (!masked.equals(text)) {
                paths.add(path);
                return TextNode.valueOf(masked);
            }
        }
        if (node.isIntegralNumber() && LONG_NUMBER.matcher(node.asText()).matches()) {
            paths.add(path);
            return TextNode.valueOf(MASK);
        }
        return node;
    }
}
