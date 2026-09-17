package vn.fisca.pdfmaker.core;

import vn.fisca.pdfmaker.api.RenderWarning;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Groups warnings by code so a repeated issue produces one warning that
 * lists its source locations.
 */
final class RenderWarningCollector {

    private static final int MAX_LISTED_LOCATIONS = 10;

    private final Map<String, String> messages = new LinkedHashMap<>();
    private final Map<String, Set<String>> locations = new LinkedHashMap<>();

    void add(String code, String message, String location) {
        messages.putIfAbsent(code, message);
        locations.computeIfAbsent(code, ignored -> new LinkedHashSet<>())
                .add(location);
    }

    List<RenderWarning> toList() {
        List<RenderWarning> result = new ArrayList<>();

        for (Map.Entry<String, String> entry : messages.entrySet()) {
            Set<String> sources = locations.get(entry.getKey());
            String listed = sources.stream()
                    .limit(MAX_LISTED_LOCATIONS)
                    .collect(Collectors.joining(", "));

            if (sources.size() > MAX_LISTED_LOCATIONS) {
                listed += ", ...";
            }

            result.add(new RenderWarning(
                    entry.getKey(),
                    entry.getValue()
                            + " (" + sources.size()
                            + " location(s): " + listed + ")"
            ));
        }

        return result;
    }
}
