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
package org.apache.camel.dsl.jbang.run.catalog;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.apache.camel.main.download.DependencyDownloaderClassLoader;
import org.apache.camel.main.download.MavenDependencyDownloader;
import org.apache.camel.support.ObjectHelper;
import org.apache.camel.util.StringHelper;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;

public final class KameletCatalogHelper {

    // the kamelets of a released catalog, by version and repositories
    private static final Map<String, Map<String, Object>> KAMELETS = new ConcurrentHashMap<>();

    private KameletCatalogHelper() {
    }

    // the index of the Kamelets in the camel-kamelets JAR (camel-kamelets 4.24 and newer)
    static final String INDEX = "META-INF/kamelets-index.json";

    public static List<String> findKameletNames(String version, String repositories) throws Exception {
        List<KameletModel> index = loadIndex(version);
        if (index != null) {
            List<String> answer = new ArrayList<>(index.size());
            for (KameletModel km : index) {
                answer.add(km.name);
            }
            return answer;
        }
        Map<String, Object> kamelets = loadKamelets(version, repositories);
        return new ArrayList<>(kamelets.keySet());
    }

    /**
     * The Kamelets of the version, with only their name, type, support level and description. When the camel-kamelets
     * JAR of this version is on the class path and has the index of its Kamelets, they come from that index, which
     * takes a few milliseconds; otherwise from the Kamelets catalog, which is downloaded and loaded (half a second or
     * more).
     */
    public static List<KameletModel> loadKameletSummaries(String version, String repositories) throws Exception {
        List<KameletModel> answer = loadIndex(version);
        if (answer == null) {
            answer = new ArrayList<>();
            for (Object o : loadKamelets(version, repositories).values()) {
                answer.add(createModel(o, false));
            }
        }
        return answer;
    }

    /**
     * The Kamelets in the index of the camel-kamelets JAR of the version on the class path, with only their name, type,
     * support level and description, or null when there is no such JAR or it has no index.
     */
    public static List<KameletModel> loadIndex(String version) {
        return loadIndex(KameletCatalogHelper.class.getClassLoader(), version);
    }

    /**
     * The Kamelets in the index of the camel-kamelets JAR of the version, or null when the class loader has no such
     * JAR, or the JAR has no index (camel-kamelets 4.23 and older), or the index cannot be read.
     */
    static List<KameletModel> loadIndex(ClassLoader cl, String version) {
        if (version == null || cl == null) {
            return null;
        }
        // the JAR of this version only: another version on the class path has other Kamelets
        String jar = "camel-kamelets-" + version + ".jar!/";
        try {
            Enumeration<URL> urls = cl.getResources(INDEX);
            while (urls.hasMoreElements()) {
                URL url = urls.nextElement();
                if (url.toString().endsWith(jar + INDEX)) {
                    // a cached connection keeps the JAR open, and Windows does not allow to delete an open file
                    URLConnection connection = url.openConnection();
                    connection.setUseCaches(false);
                    try (InputStream is = connection.getInputStream()) {
                        return parseIndex(is);
                    }
                }
            }
        } catch (Exception e) {
            // the catalog has the same Kamelets
        }
        return null;
    }

    static List<KameletModel> parseIndex(InputStream is) throws Exception {
        JsonObject root = (JsonObject) Jsoner.deserialize(new InputStreamReader(is, StandardCharsets.UTF_8));
        JsonArray kamelets = root.getCollection("kamelets");
        if (kamelets == null) {
            return null;
        }
        List<KameletModel> answer = new ArrayList<>(kamelets.size());
        for (Object o : kamelets) {
            JsonObject jo = (JsonObject) o;
            KameletModel km = new KameletModel();
            km.name = jo.getString("name");
            km.type = jo.getString("type");
            km.supportLevel = jo.getString("supportLevel");
            km.description = jo.getString("description");
            if (km.name != null) {
                answer.add(km);
            }
        }
        return answer;
    }

    public static KameletModel createModel(Object kamelet, boolean all) throws Exception {
        KameletModel km = new KameletModel();
        km.name = getName(kamelet);
        km.type = getType(kamelet);
        km.supportLevel = getSupportLevel(kamelet);
        km.description = getDescription(kamelet);
        if (all) {
            km.dependencies = getDependencies(kamelet);
            km.dataTypes = getDataTypes(kamelet);

            Map<String, Object> props = getProperties(kamelet);
            if (props != null) {
                km.properties = new LinkedHashMap<>();
                for (var es : props.entrySet()) {
                    KameletOptionModel om = createOptionModel(es.getKey(), es.getValue());
                    km.properties.put(om.name, om);
                }
                // some options are required
                List<String> required = getRequired(kamelet);
                if (required != null && !required.isEmpty()) {
                    for (var r : required) {
                        KameletOptionModel om = km.properties.get(r);
                        if (om != null) {
                            om.required = true;
                        }
                    }
                }
            }
        }
        return km;
    }

    private static KameletOptionModel createOptionModel(String name, Object prop) throws Exception {
        KameletOptionModel om = new KameletOptionModel();
        om.name = name;
        om.description = getPropertyDescription(prop);
        om.type = getPropertyType(prop);
        om.defaultValue = getPropertyDefaultValue(prop);
        om.example = getPropertyExample(prop);
        om.enumValues = getPropertyEnum(prop);
        return om;
    }

    private static List<String> getRequired(Object kamelet) throws Exception {
        Method m = kamelet.getClass().getMethod("getSpec");
        Object spec = ObjectHelper.invokeMethod(m, kamelet);
        m = spec.getClass().getMethod("getDefinition");
        Object def = ObjectHelper.invokeMethod(m, spec);
        m = def.getClass().getMethod("getRequired");
        return (List<String>) ObjectHelper.invokeMethod(m, def);
    }

    private static String getPropertyDescription(Object prop) throws Exception {
        Method m = prop.getClass().getMethod("getDescription");
        return (String) ObjectHelper.invokeMethod(m, prop);
    }

    private static String getPropertyType(Object prop) throws Exception {
        Method m = prop.getClass().getMethod("getType");
        return (String) ObjectHelper.invokeMethod(m, prop);
    }

    private static String getPropertyExample(Object prop) throws Exception {
        Method m = prop.getClass().getMethod("getExample");
        Object en = unwrap(ObjectHelper.invokeMethod(m, prop));
        if (en != null) {
            String t = en.toString();
            return StringHelper.removeLeadingAndEndingQuotes(t);
        }
        return null;
    }

    private static String getPropertyDefaultValue(Object prop) throws Exception {
        Method m = prop.getClass().getMethod("get_default");
        Object dn = unwrap(ObjectHelper.invokeMethod(m, prop));
        if (dn != null) {
            String t = dn.toString();
            return StringHelper.removeLeadingAndEndingQuotes(t);
        }
        return null;
    }

    /**
     * The value of a default, example or enum value of the Kamelet model, which wraps it in an AnyType whose toString
     * is AnyType(value=1000): the docs showed that instead of 1000.
     */
    private static Object unwrap(Object value) {
        if (value != null && value.getClass().getSimpleName().equals("AnyType")) {
            try {
                return ObjectHelper.invokeMethod(value.getClass().getMethod("getValue"), value);
            } catch (Exception e) {
                // not the AnyType we know: its text
            }
        }
        return value;
    }

    private static List<String> getPropertyEnum(Object prop) throws Exception {
        List<String> answer = new ArrayList<>();
        Method m = prop.getClass().getMethod("get_enum");
        List<Object> list = (List<Object>) ObjectHelper.invokeMethod(m, prop);
        if (list != null && !list.isEmpty()) {
            for (var en : list) {
                String t = String.valueOf(unwrap(en));
                t = StringHelper.removeLeadingAndEndingQuotes(t);
                answer.add(t);
            }
        }
        return answer.isEmpty() ? null : answer;
    }

    private static String getName(Object kamelet) throws Exception {
        Method m = kamelet.getClass().getMethod("getMetadata");
        Object meta = ObjectHelper.invokeMethod(m, kamelet);
        m = meta.getClass().getMethod("getName");
        return (String) ObjectHelper.invokeMethod(m, meta);
    }

    public static Map<String, Object> loadKamelets(String version, String repositories) throws Exception {
        // a released catalog does not change, and loading it scans the classpath: a JVM that runs several commands
        // (camel shell, the TUI, the MCP server, the tests) loads it once
        boolean release = version != null && !version.endsWith("-SNAPSHOT");
        String key = version + "|" + repositories;
        if (release) {
            Map<String, Object> answer = KAMELETS.get(key);
            if (answer != null) {
                return answer;
            }
        }
        var tccLoader = Thread.currentThread().getContextClassLoader();
        try (MavenDependencyDownloader downloader = new MavenDependencyDownloader()) {
            ClassLoader cl = createClassLoader();
            downloader.setClassLoader(cl);
            downloader.setRepositories(repositories);
            downloader.start();
            downloader.downloadDependency("org.apache.camel.kamelets", "camel-kamelets-catalog", version);

            Thread.currentThread().setContextClassLoader(cl);
            Class<?> clazz = cl.loadClass("org.apache.camel.kamelets.catalog.KameletsCatalog");
            Object catalog = clazz.getDeclaredConstructor().newInstance();
            Method m = clazz.getMethod("getKamelets");
            Map<String, Object> answer = (Map<String, Object>) ObjectHelper.invokeMethod(m, catalog);
            if (release && answer != null) {
                answer = Collections.unmodifiableMap(answer);
                // another thread may have loaded it at the same time (such as exports that run in parallel): the
                // callers share the first one
                Map<String, Object> existing = KAMELETS.putIfAbsent(key, answer);
                if (existing != null) {
                    answer = existing;
                }
            }
            return answer;
        } finally {
            Thread.currentThread().setContextClassLoader(tccLoader);
        }
    }

    public static InputStream loadKameletYamlSchema(String name, String version, String repositories) throws Exception {
        var tccLoader = Thread.currentThread().getContextClassLoader();
        try (MavenDependencyDownloader downloader = new MavenDependencyDownloader()) {
            ClassLoader cl = createClassLoader();
            downloader.setClassLoader(cl);
            downloader.setRepositories(repositories);
            downloader.start();
            downloader.downloadDependency("org.apache.camel.kamelets", "camel-kamelets-catalog", version);
            Thread.currentThread().setContextClassLoader(cl);
            return cl.getResourceAsStream("kamelets/" + name + ".kamelet.yaml");
        } finally {
            Thread.currentThread().setContextClassLoader(tccLoader);
        }
    }

    public static KameletModel loadKameletModel(String name, String version, String repositories) throws Exception {
        Map<String, Object> kamelets = loadKamelets(version, repositories);
        if (kamelets != null) {
            Object k = kamelets.get(name);
            if (k != null) {
                return createModel(k, true);
            }
        }
        return null;
    }

    private static ClassLoader createClassLoader() {
        ClassLoader parentCL = KameletCatalogHelper.class.getClassLoader();
        return new DependencyDownloaderClassLoader(parentCL);
    }

    private static String getType(Object kamelet) throws Exception {
        Method m = kamelet.getClass().getMethod("getMetadata");
        Object meta = ObjectHelper.invokeMethod(m, kamelet);
        m = meta.getClass().getMethod("getLabels");
        @SuppressWarnings("unchecked")
        Map<String, String> labels = (Map<String, String>) ObjectHelper.invokeMethod(m, meta);
        if (labels != null) {
            return labels.get("camel.apache.org/kamelet.type");
        }
        return null;
    }

    private static String getSupportLevel(Object kamelet) throws Exception {
        Method m = kamelet.getClass().getMethod("getMetadata");
        Object meta = ObjectHelper.invokeMethod(m, kamelet);
        m = meta.getClass().getMethod("getAnnotations");
        @SuppressWarnings("unchecked")
        Map<String, String> anns = (Map<String, String>) ObjectHelper.invokeMethod(m, meta);
        if (anns != null) {
            return anns.get("camel.apache.org/kamelet.support.level");
        }
        return null;
    }

    private static String getDescription(Object kamelet) throws Exception {
        Method m = kamelet.getClass().getMethod("getSpec");
        Object spec = ObjectHelper.invokeMethod(m, kamelet);
        m = spec.getClass().getMethod("getDefinition");
        Object def = ObjectHelper.invokeMethod(m, spec);
        m = def.getClass().getMethod("getDescription");
        return (String) ObjectHelper.invokeMethod(m, def);
    }

    private static Map<String, Object> getProperties(Object kamelet) throws Exception {
        Method m = kamelet.getClass().getMethod("getSpec");
        Object spec = ObjectHelper.invokeMethod(m, kamelet);
        m = spec.getClass().getMethod("getDefinition");
        Object def = ObjectHelper.invokeMethod(m, spec);
        m = def.getClass().getMethod("getProperties");
        return (Map<String, Object>) ObjectHelper.invokeMethod(m, def);
    }

    /**
     * The data types of the Kamelet (spec.dataTypes): per direction, its types, with the default marked. The format of
     * a type is its scheme and format as Camel joins them to the name of the data type transformer
     * (KameletRoutesBuilderLoader): aws2-s3:application-cloudevents.
     */
    @SuppressWarnings("unchecked")
    private static List<KameletDataTypeModel> getDataTypes(Object kamelet) throws Exception {
        List<KameletDataTypeModel> answer = new ArrayList<>();
        Method m = kamelet.getClass().getMethod("getSpec");
        Object spec = ObjectHelper.invokeMethod(m, kamelet);
        m = spec.getClass().getMethod("getDataTypes");
        Map<String, Object> dataTypes = (Map<String, Object>) ObjectHelper.invokeMethod(m, spec);
        if (dataTypes == null) {
            return answer;
        }
        for (Map.Entry<String, Object> direction : dataTypes.entrySet()) {
            Object dt = direction.getValue();
            String defaultType = (String) ObjectHelper.invokeMethod(dt.getClass().getMethod("get_default"), dt);
            Map<String, Object> types
                    = (Map<String, Object>) ObjectHelper.invokeMethod(dt.getClass().getMethod("getTypes"), dt);
            if (types == null) {
                continue;
            }
            for (Map.Entry<String, Object> type : types.entrySet()) {
                Object t = type.getValue();
                String scheme = (String) ObjectHelper.invokeMethod(t.getClass().getMethod("getScheme"), t);
                String format = (String) ObjectHelper.invokeMethod(t.getClass().getMethod("getFormat"), t);
                KameletDataTypeModel model = new KameletDataTypeModel();
                model.direction = direction.getKey();
                model.name = type.getKey();
                model.format = format != null && scheme != null ? scheme + ":" + format : format;
                model.mediaType = (String) ObjectHelper.invokeMethod(t.getClass().getMethod("getMediaType"), t);
                model.description = (String) ObjectHelper.invokeMethod(t.getClass().getMethod("getDescription"), t);
                model.defaultType = type.getKey().equals(defaultType);
                answer.add(model);
            }
        }
        return answer;
    }

    private static List<String> getDependencies(Object kamelet) throws Exception {
        List<String> answer = new ArrayList<>();
        Method m = kamelet.getClass().getMethod("getSpec");
        Object spec = ObjectHelper.invokeMethod(m, kamelet);
        m = spec.getClass().getMethod("getDependencies");
        @SuppressWarnings("unchecked")
        List<Object> list = (List<Object>) ObjectHelper.invokeMethod(m, spec);
        if (list != null && !list.isEmpty()) {
            for (var en : list) {
                String t = en.toString();
                t = StringHelper.removeLeadingAndEndingQuotes(t);
                answer.add(t);
            }
        }
        return answer.isEmpty() ? null : answer;
    }

}
