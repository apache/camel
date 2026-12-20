/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.apache.camel.dsl.jbang.core.commands.ai;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What a data format does that its answer alone does not tell, where a model of the A/B runs went on guessing
 * (CAMEL-28616): the XML that Jackson writes for a Map, the names of the Jackson features, and the header option of
 * csv.
 */
final class DataFormatNotes {

    // "Enable feature: XmlWriteFeature.WRAP_ROOT_VALUE cannot be converted to an accepted enum of types [A,B]", or
    // "... cannot contain more than one '.'", as the Jackson data formats (jackson, jacksonXml, cbor) say it
    private static final Pattern FEATURE_ERROR = Pattern.compile(
            "(Enable|Disable) feature: (\\S+) cannot (?:be converted to an accepted enum of types \\[([^]]*)]"
                                                                 + "|contain more than one '\\.')");

    // the class of each feature type the Jackson data formats name, Jackson 3 first, then Jackson 2
    private static final Map<String, List<String>> FEATURE_TYPES = new LinkedHashMap<>();

    static {
        FEATURE_TYPES.put("SerializationFeature",
                List.of("tools.jackson.databind.SerializationFeature", "com.fasterxml.jackson.databind.SerializationFeature"));
        FEATURE_TYPES.put("DeserializationFeature",
                List.of("tools.jackson.databind.DeserializationFeature",
                        "com.fasterxml.jackson.databind.DeserializationFeature"));
        FEATURE_TYPES.put("MapperFeature",
                List.of("tools.jackson.databind.MapperFeature", "com.fasterxml.jackson.databind.MapperFeature"));
        FEATURE_TYPES.put("DateTimeFeature", List.of("tools.jackson.databind.cfg.DateTimeFeature"));
        FEATURE_TYPES.put("EnumFeature", List.of("tools.jackson.databind.cfg.EnumFeature"));
        FEATURE_TYPES.put("JsonNodeFeature", List.of("tools.jackson.databind.cfg.JsonNodeFeature"));
        FEATURE_TYPES.put("StreamReadFeature", List.of("tools.jackson.core.StreamReadFeature"));
        FEATURE_TYPES.put("StreamWriteFeature", List.of("tools.jackson.core.StreamWriteFeature"));
        FEATURE_TYPES.put("XmlReadFeature", List.of("tools.jackson.dataformat.xml.XmlReadFeature"));
        FEATURE_TYPES.put("XmlWriteFeature", List.of("tools.jackson.dataformat.xml.XmlWriteFeature"));
        FEATURE_TYPES.put("FromXmlParser.Feature", List.of("com.fasterxml.jackson.dataformat.xml.deser.FromXmlParser$Feature"));
    }

    private static final int MAX_SIMILAR = 20;

    private DataFormatNotes() {
    }

    /**
     * Jackson writes a Map as XML with the name of its class as the root, and a list in it as its key repeated, with no
     * element around them. A model that needed XML of a given shape (an XSD) tried to rename the root with
     * WRAP_ROOT_VALUE in ten spellings; the runs that passed built the XML instead.
     *
     * @return the note for a marshal of a Map or List with jacksonXml, else null
     */
    static String xmlOfData(String dataFormat, boolean marshal, Object data) {
        if (!marshal || data == null || !"jacksonXml".equals(dataFormat)) {
            return null;
        }
        return "jacksonXml writes a Map or List with the name of its Java class as the root element (<LinkedHashMap>,"
               + " <ArrayList>), and a list in a Map as its key repeated for each element; no option renames them. For"
               + " XML of a given shape (such as an XSD asks for), build it: a groovy MarkupBuilder or a template"
               + " (velocity, freemarker), or marshal a Java class with Jackson XML annotations (@JacksonXmlRootElement,"
               + " @JacksonXmlElementWrapper)";
    }

    /**
     * The header option of csv takes the names of the columns: header: true makes one column named true, and every line
     * a Map of true to its first value, which looks like an answer.
     *
     * @return the note when csv has header true or false, else null
     */
    static String csvHeader(String dataFormat, Map<String, Object> options) {
        if (!"csv".equals(dataFormat) || options == null) {
            return null;
        }
        for (Map.Entry<String, Object> option : options.entrySet()) {
            String value = option.getValue() != null ? option.getValue().toString().strip() : "";
            if ("header".equalsIgnoreCase(option.getKey())
                    && ("true".equalsIgnoreCase(value) || "false".equalsIgnoreCase(value))) {
                return "header takes the names of the columns, such as header: sku,qty,price (header: " + value
                       + " names one column " + value + "); to take the names from the first line, use useMaps: true"
                       + " (a Map for each line) without header";
            }
        }
        return null;
    }

    /**
     * The error of a feature name that a Jackson data format does not know lists the types only; a model guessed the
     * name in many spellings. The hint says which type has the name, or the names of the type that was meant, or the
     * names like it.
     *
     * @param  error   the error of the data format
     * @param  loader  the class loader that has the Jackson of the data format
     * @param  marshal whether it was a marshal, whose features are the ones to write
     * @return         the hint, or null when the error is about something else, or the class loader does not have the
     *                 feature types it names
     */
    static String features(String error, ClassLoader loader, boolean marshal) {
        Matcher m = error != null ? FEATURE_ERROR.matcher(error) : null;
        if (m == null || !m.find()) {
            return null;
        }
        String given = m.group(2);
        int dot = given.lastIndexOf('.');
        String name = given.substring(dot + 1);
        String type = dot > 0 ? given.substring(0, dot) : null;
        List<String> listed = m.group(3) != null
                ? Arrays.stream(m.group(3).split(",")).map(String::strip).toList()
                : List.copyOf(FEATURE_TYPES.keySet());
        // Jackson 3 when the data format names a type only Jackson 3 has
        boolean jackson3 = m.group(3) == null || listed.contains("StreamReadFeature");
        Map<String, List<String>> names = new LinkedHashMap<>();
        for (String t : listed) {
            List<String> constants = constants(loader, t, jackson3);
            if (constants != null) {
                names.put(t, constants);
            }
        }
        boolean incomplete = m.group(3) != null
                && listed.stream().anyMatch(t -> FEATURE_TYPES.containsKey(t) && !names.containsKey(t));
        if (names.isEmpty() || incomplete) {
            // this class loader has not the Jackson of the data format (jacksonXml has its own features)
            return null;
        }
        String form = "a feature is NAME or TYPE.NAME, with TYPE one of " + String.join(", ", names.keySet());
        List<String> having = names.entrySet().stream().filter(e -> e.getValue().contains(name)).map(Map.Entry::getKey)
                .toList();
        if (!having.isEmpty()) {
            return form + "; " + name + " is a " + String.join(" and a ", having) + ": " + having.get(0) + "." + name;
        }
        if (type != null && names.containsKey(type)) {
            return form + "; " + type + " has no " + name + ", its names are: " + String.join(", ", names.get(type));
        }
        List<String> similar = similar(name, names);
        if (!similar.isEmpty()) {
            return form + "; no type has " + name + ", names like it: " + String.join(", ", similar);
        }
        // the names for the direction: the write features for marshal, the read features for unmarshal
        List<String> direction = new ArrayList<>();
        names.forEach((t, constants) -> {
            boolean write = t.startsWith("Serialization") || t.contains("Write");
            boolean read = t.startsWith("Deserialization") || t.contains("Read") || t.startsWith("FromXmlParser");
            if (marshal ? write : read) {
                constants.forEach(c -> direction.add(t + "." + c));
            }
        });
        return form + "; no type has " + name + (direction.isEmpty()
                ? "" : ", the names to "
                       + (marshal ? "marshal" : "unmarshal")
                       + " with are: "
                       + String.join(", ", direction));
    }

    /** The names of the constants of a feature type, or null when the class loader does not have it. */
    private static List<String> constants(ClassLoader loader, String type, boolean jackson3) {
        List<String> classes = FEATURE_TYPES.get(type);
        if (classes == null) {
            return null;
        }
        for (String className : classes) {
            if (jackson3 != className.startsWith("tools.") && classes.size() > 1) {
                continue;
            }
            try {
                Object[] values = Class.forName(className, false, loader).getEnumConstants();
                if (values != null) {
                    return Arrays.stream(values).map(v -> ((Enum<?>) v).name()).toList();
                }
            } catch (ClassNotFoundException | LinkageError e) {
                // not in this Jackson
            }
        }
        return null;
    }

    /** The names that share a word with the name, such as SINGLE or ELEMENT, as TYPE.NAME. */
    private static List<String> similar(String name, Map<String, List<String>> names) {
        List<String> words = Arrays.stream(name.toUpperCase(Locale.ROOT).split("_")).filter(w -> w.length() >= 4)
                .toList();
        List<String> similar = new ArrayList<>();
        names.forEach((t, constants) -> constants.stream()
                .filter(c -> words.stream().anyMatch(w -> Arrays.asList(c.split("_")).contains(w)))
                .forEach(c -> similar.add(t + "." + c)));
        return similar.size() > MAX_SIMILAR ? similar.subList(0, MAX_SIMILAR) : similar;
    }
}
