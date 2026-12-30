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
package org.apache.camel.tooling.model;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.apache.camel.tooling.model.ComponentModel.ComponentOptionModel;
import org.apache.camel.tooling.model.ComponentModel.EndpointHeaderModel;
import org.apache.camel.tooling.model.ComponentModel.EndpointOptionModel;
import org.apache.camel.tooling.model.DataFormatModel.DataFormatOptionModel;
import org.apache.camel.tooling.model.EipModel.EipOptionModel;
import org.apache.camel.tooling.model.JBangCommandModel.JBangCommand;
import org.apache.camel.tooling.model.JBangCommandModel.JBangCommandArgument;
import org.apache.camel.tooling.model.JBangCommandModel.JBangCommandOption;
import org.apache.camel.tooling.model.JBangModel.JBangGroupModel;
import org.apache.camel.tooling.model.JBangModel.JBangOptionModel;
import org.apache.camel.tooling.model.LanguageModel.LanguageOptionModel;
import org.apache.camel.tooling.model.MainModel.MainGroupModel;
import org.apache.camel.tooling.model.MainModel.MainOptionModel;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;

public final class JsonMapper {

    private static final String SECURITY = "security";
    private static final String INSECURE_VALUE = "insecureValue";

    private JsonMapper() {
    }

    public static BaseModel<?> generateModel(Path file) {
        try {
            String json = Files.readString(file);
            return generateModel(json);
        } catch (IOException e) {
            throw new RuntimeException("Error reading json file: " + file, e);
        }
    }

    public static BaseModel<?> generateModel(String json) {
        JsonObject obj = deserialize(json);
        return generateModel(obj);
    }

    public static BaseModel<?> generateModel(JsonObject obj) {
        if (obj.containsKey("component")) {
            return generateComponentModel(obj);
        } else if (obj.containsKey("language")) {
            return generateLanguageModel(obj);
        } else if (obj.containsKey("dataformat")) {
            return generateDataFormatModel(obj);
        } else if (obj.containsKey("transformer")) {
            return generateTransformerModel(obj);
        } else if (obj.containsKey("console")) {
            return generateDevConsoleModel(obj);
        } else if (obj.containsKey("other")) {
            return generateOtherModel(obj);
        } else if (obj.containsKey("model")) {
            return generateEipModel(obj);
        } else if (obj.containsKey("bean")) {
            return generatePojoBeanModel(obj);
        } else if (obj.containsKey("api")) {
            return generateApiReferenceModel(obj);
        } else {
            return null;
        }
    }

    public static ComponentModel generateComponentModel(String json) {
        JsonObject obj = deserialize(json);
        return generateComponentModel(obj);
    }

    public static ComponentModel generateComponentModel(JsonObject obj) {
        JsonObject mobj = (JsonObject) obj.get("component");
        ComponentModel model = new ComponentModel();
        parseComponentModel(mobj, model);
        model.setBodyTypes(parseBodyTypes(obj.getMap("bodyTypes")));
        JsonObject mcprp = (JsonObject) obj.get("componentProperties");
        if (mcprp != null) {
            for (Map.Entry<String, Object> entry : mcprp.entrySet()) {
                JsonObject mp = (JsonObject) entry.getValue();
                ComponentOptionModel option = new ComponentOptionModel();
                parseOption(mp, option, entry.getKey());
                model.addComponentOption(option);
            }
        }
        JsonObject headers = (JsonObject) obj.get("headers");
        if (headers != null) {
            for (Map.Entry<String, Object> entry : headers.entrySet()) {
                JsonObject mp = (JsonObject) entry.getValue();
                EndpointHeaderModel header = new EndpointHeaderModel();
                parseOption(mp, header, entry.getKey());
                header.setConstantName(mp.getString("constantName"));
                model.addEndpointHeader(header);
            }
        }
        JsonObject mprp = (JsonObject) obj.get("properties");
        if (mprp != null) {
            for (Map.Entry<String, Object> entry : mprp.entrySet()) {
                JsonObject mp = (JsonObject) entry.getValue();
                EndpointOptionModel option = new EndpointOptionModel();
                parseOption(mp, option, entry.getKey());
                model.addEndpointOption(option);
            }
        }
        JsonObject mprap = (JsonObject) obj.get("apis");
        if (mprap != null) {
            for (Map.Entry<String, Object> entry : mprap.entrySet()) {
                String name = entry.getKey();
                JsonObject mp = (JsonObject) entry.getValue();
                ApiModel am = new ApiModel();
                am.setName(name);
                am.setDescription(mp.getStringOrDefault("description", ""));
                am.setConsumerOnly(mp.getBooleanOrDefault("consumerOnly", false));
                am.setProducerOnly(mp.getBooleanOrDefault("producerOnly", false));
                model.getApiOptions().add(am);
                Collection<String> aliases = mp.getCollection("aliases");
                if (aliases != null && !aliases.isEmpty()) {
                    aliases.forEach(am::addAlias);
                }
                JsonObject mm = (JsonObject) mp.get("methods");
                if (mm != null) {
                    for (Map.Entry<String, Object> mme : mm.entrySet()) {
                        JsonObject mmp = (JsonObject) mme.getValue();
                        ApiMethodModel amm = am.newMethod(mme.getKey());
                        Collection<String> signatures = mmp.getCollection("signatures");
                        if (signatures != null && !signatures.isEmpty()) {
                            signatures.forEach(amm::addSignature);
                        }
                        amm.setDescription(mmp.getStringOrDefault("description", ""));
                    }
                }
            }
        }
        parseDstWorlds(obj.getMap("dstWorlds"), model);
        mprap = (JsonObject) obj.get("apiProperties");
        if (mprap != null) {
            for (Map.Entry<String, Object> entry : mprap.entrySet()) {
                JsonObject mp = (JsonObject) entry.getValue();
                String name = entry.getKey();
                ApiModel am = model.getApiOptions().stream().filter(a -> a.getName().equals(name)).findFirst().orElse(null);
                if (am == null) {
                    throw new RuntimeException("Invalid json. Cannot find ApiModel with name: " + name);
                }
                JsonObject mm = (JsonObject) mp.get("methods");
                if (mm != null) {
                    for (Map.Entry<String, Object> mme : mm.entrySet()) {
                        JsonObject mmp = (JsonObject) mme.getValue();
                        String mname = mme.getKey();
                        ApiMethodModel amm
                                = am.getMethods().stream().filter(a -> a.getName().equals(mname)).findFirst().orElse(null);
                        if (amm == null) {
                            throw new RuntimeException("Invalid json. Cannot find ApiMethodModel with name: " + mname);
                        }
                        JsonObject properties = (JsonObject) mmp.get("properties");
                        if (properties != null) {
                            for (Map.Entry<String, Object> pe : properties.entrySet()) {
                                JsonObject prop = (JsonObject) pe.getValue();
                                ComponentModel.ApiOptionModel option = new ComponentModel.ApiOptionModel();
                                parseOption(prop, option, pe.getKey());
                                option.setOptional(prop.getBooleanOrDefault("optional", false));
                                amm.addApiOptionModel(option);
                            }
                        }
                    }
                }
            }
        }
        return model;
    }

    public static void parseComponentModel(JsonObject mobj, ComponentModel model) {
        parseModel(mobj, model);
        model.setScheme(mobj.getString("scheme"));
        model.setExtendsScheme(mobj.getString("extendsScheme"));
        model.setAlternativeSchemes(mobj.getString("alternativeSchemes"));
        model.setSyntax(mobj.getString("syntax"));
        model.setAlternativeSyntax(mobj.getString("alternativeSyntax"));
        model.setAsync(mobj.getBooleanOrDefault("async", false));
        model.setApi(mobj.getBooleanOrDefault("api", false));
        model.setApiSyntax(mobj.getString("apiSyntax"));
        model.setConsumerOnly(mobj.getBooleanOrDefault("consumerOnly", false));
        model.setProducerOnly(mobj.getBooleanOrDefault("producerOnly", false));
        model.setLenientProperties(mobj.getBooleanOrDefault("lenientProperties", false));
        model.setBrowsable(mobj.getBooleanOrDefault("browsable", false));
        model.setRemote(mobj.getBooleanOrDefault("remote", false));
        model.setInternal(mobj.getBooleanOrDefault("internal", false));
        parseArtifact(mobj, model);
    }

    private static void parseArtifact(JsonObject mobj, ArtifactModel<?> model) {
        model.setGroupId(mobj.getString("groupId"));
        model.setArtifactId(mobj.getString("artifactId"));
        model.setVersion(mobj.getString("version"));
    }

    public static String createParameterJsonSchema(ComponentModel model) {
        JsonObject wrapper = asJsonObject(model);
        return serialize(wrapper);
    }

    public static JsonObject asJsonObject(ComponentModel model) {
        JsonObject obj = new JsonObject();
        baseToJson(model, obj);
        artifactToJson(model, obj);
        obj.put("scheme", model.getScheme());
        obj.put("extendsScheme", model.getExtendsScheme());
        obj.put("alternativeSchemes", model.getAlternativeSchemes());
        obj.put("syntax", model.getSyntax());
        obj.put("alternativeSyntax", model.getAlternativeSyntax());
        obj.put("async", model.isAsync());
        obj.put("api", model.isApi());
        if (model.isApi()) {
            obj.put("apiSyntax", model.getApiSyntax());
        }
        obj.put("consumerOnly", model.isConsumerOnly());
        obj.put("producerOnly", model.isProducerOnly());
        obj.put("lenientProperties", model.isLenientProperties());
        obj.put("browsable", model.isBrowsable());
        obj.put("remote", model.isRemote());
        // only written for the few internal components; a catalog without it reads as not internal
        if (model.isInternal()) {
            obj.put("internal", true);
        }
        obj.put("verifiers", model.getVerifiers());
        obj.entrySet().removeIf(e -> e.getValue() == null);
        JsonObject wrapper = new JsonObject();
        wrapper.put("component", obj);
        wrapper.put("componentProperties", asJsonObject(model.getComponentOptions()));
        final List<EndpointHeaderModel> headers = model.getEndpointHeaders();
        if (!headers.isEmpty()) {
            wrapper.put("headers", asJsonObject(headers));
        }
        bodyTypesToJson(model, wrapper);
        wrapper.put("properties", asJsonObject(model.getEndpointOptions()));
        if (!model.getApiOptions().isEmpty()) {
            wrapper.put("apis", apiModelAsJsonObject(model.getApiOptions(), false));
            wrapper.put("apiProperties", apiModelAsJsonObject(model.getApiOptions(), true));
        }
        if (!model.getDstWorlds().isEmpty()) {
            wrapper.put("dstWorlds", asJsonObjectDstWorlds(model.getDstWorlds()));
        }
        return wrapper;
    }

    /** The fake worlds of the deterministic simulation tests of a component, by the simple name of the world class. */
    private static void parseDstWorlds(JsonObject json, ComponentModel model) {
        if (json == null) {
            return;
        }
        for (Map.Entry<String, Object> entry : json.entrySet()) {
            JsonObject mp = (JsonObject) entry.getValue();
            DstWorldModel world = new DstWorldModel();
            world.setName(entry.getKey());
            world.setJavaType(mp.getString("javaType"));
            world.setFake(mp.getString("fake"));
            world.setCovers(stringList(mp.getCollection("covers")));
            world.setFaults(stringList(mp.getCollection("faults")));
            world.setInvariants(stringList(mp.getCollection("invariants")));
            world.setIssues(stringList(mp.getCollection("issues")));
            world.setTests(stringList(mp.getCollection("tests")));
            model.addDstWorld(world);
        }
    }

    /**
     * The fake worlds of a component as the catalog has them: an object per world, by the simple name of the world
     * class, with its class, its fake, what it covers, the faults it injects, the invariants it checks, its JIRA issues
     * and the DST tests that run it (CAMEL-26438).
     */
    public static JsonObject asJsonObjectDstWorlds(List<DstWorldModel> worlds) {
        JsonObject json = new JsonObject();
        for (DstWorldModel world : worlds) {
            JsonObject jo = new JsonObject();
            jo.put("javaType", world.getJavaType());
            jo.put("fake", world.getFake());
            jo.put("covers", world.getCovers());
            jo.put("faults", world.getFaults());
            jo.put("invariants", world.getInvariants());
            jo.put("issues", world.getIssues());
            jo.put("tests", world.getTests());
            jo.entrySet().removeIf(e -> e.getValue() == null);
            json.put(world.getName(), jo);
        }
        return json;
    }

    public static DataFormatModel generateDataFormatModel(String json) {
        JsonObject obj = deserialize(json);
        return generateDataFormatModel(obj);
    }

    public static DataFormatModel generateDataFormatModel(JsonObject obj) {
        JsonObject mobj = (JsonObject) obj.get("dataformat");
        DataFormatModel model = new DataFormatModel();
        parseModel(mobj, model);
        model.setBodyTypes(parseBodyTypes(obj.getMap("bodyTypes")));
        parseArtifact(mobj, model);
        model.setModelName(mobj.getString("modelName"));
        model.setModelJavaType(mobj.getString("modelJavaType"));
        JsonObject mprp = (JsonObject) obj.get("properties");
        for (Map.Entry<String, Object> entry : mprp.entrySet()) {
            JsonObject mp = (JsonObject) entry.getValue();
            DataFormatOptionModel option = new DataFormatOptionModel();
            parseOption(mp, option, entry.getKey());
            model.addOption(option);
        }
        return model;
    }

    public static String createParameterJsonSchema(DataFormatModel model) {
        JsonObject wrapper = asJsonObject(model);
        return serialize(wrapper);
    }

    public static JsonObject asJsonObject(DataFormatModel model) {
        JsonObject obj = new JsonObject();
        baseToJson(model, obj);
        artifactToJson(model, obj);

        obj.put("modelName", model.getModelName());
        obj.put("modelJavaType", model.getModelJavaType());
        obj.entrySet().removeIf(e -> e.getValue() == null);
        JsonObject wrapper = new JsonObject();
        wrapper.put("dataformat", obj);
        bodyTypesToJson(model, wrapper);
        wrapper.put("properties", asJsonObject(model.getOptions()));
        return wrapper;
    }

    public static EipModel generateEipModel(String json) {
        JsonObject obj = deserialize(json);
        return generateEipModel(obj);
    }

    public static EipModel generateEipModel(JsonObject obj) {
        JsonObject mobj = (JsonObject) obj.get("model");
        EipModel model = new EipModel();
        parseModel(mobj, model);
        model.setAbstractModel(mobj.getBooleanOrDefault("abstract", false));
        model.setInput(mobj.getBooleanOrDefault("input", false));
        model.setOutput(mobj.getBooleanOrDefault("output", false));
        JsonObject mprp = (JsonObject) obj.get("properties");
        if (mprp != null) {
            for (Map.Entry<String, Object> entry : mprp.entrySet()) {
                JsonObject mp = (JsonObject) entry.getValue();
                EipOptionModel option = new EipOptionModel();
                parseOption(mp, option, entry.getKey());
                model.addOption(option);
            }
        }
        mprp = (JsonObject) obj.get("exchangeProperties");
        if (mprp != null) {
            for (Map.Entry<String, Object> entry : mprp.entrySet()) {
                JsonObject mp = (JsonObject) entry.getValue();
                EipOptionModel option = new EipOptionModel();
                parseOption(mp, option, entry.getKey());
                model.addExchangeProperty(option);
            }
        }
        model.setBodyTypes(parseBodyTypes(obj.getMap("bodyTypes")));
        return model;
    }

    public static PojoBeanModel generatePojoBeanModel(String json) {
        JsonObject obj = deserialize(json);
        return generatePojoBeanModel(obj);
    }

    public static PojoBeanModel generatePojoBeanModel(JsonObject obj) {
        JsonObject mobj = (JsonObject) obj.get("bean");
        PojoBeanModel model = new PojoBeanModel();
        parseModel(mobj, model);
        parseArtifact(mobj, model);
        model.setInterfaceType(mobj.getString("interfaceType"));
        JsonObject mprp = (JsonObject) mobj.get("properties");
        if (mprp != null) {
            for (Map.Entry<String, Object> entry : mprp.entrySet()) {
                JsonObject mp = (JsonObject) entry.getValue();
                PojoBeanModel.PojoBeanOptionModel option = new PojoBeanModel.PojoBeanOptionModel();
                parseOption(mp, option, entry.getKey());
                model.addOption(option);
            }
        }
        return model;
    }

    public static ApiReferenceModel generateApiReferenceModel(String json) {
        JsonObject obj = deserialize(json);
        return generateApiReferenceModel(obj);
    }

    public static ApiReferenceModel generateApiReferenceModel(JsonObject obj) {
        JsonObject mobj = (JsonObject) obj.get("api");
        ApiReferenceModel model = new ApiReferenceModel();
        parseModel(mobj, model);
        parseArtifact(mobj, model);
        JsonObject methods = (JsonObject) mobj.get("methods");
        if (methods != null) {
            for (Map.Entry<String, Object> entry : methods.entrySet()) {
                JsonObject mp = (JsonObject) entry.getValue();
                ApiReferenceModel.ApiMethodOptionModel method = new ApiReferenceModel.ApiMethodOptionModel();
                method.setName(entry.getKey());
                Integer idx = mp.getInteger("index");
                if (idx != null) {
                    method.setIndex(idx);
                }
                method.setJavaType(mp.getString("javaType"));
                method.setDescription(mp.getString("description"));
                method.setDeprecated(mp.getBooleanOrDefault("deprecated", false));
                method.setImportant(mp.getBooleanOrDefault("important", false));
                mp.getCollectionOrDefault("signatures", List.of()).forEach(o -> method.addSignature(o.toString()));
                mp.getCollectionOrDefault("examples", List.of()).forEach(o -> method.addExample(o.toString()));
                model.addOption(method);
            }
        }
        return model;
    }

    public static String createParameterJsonSchema(ApiReferenceModel model) {
        JsonObject wrapper = asJsonObject(model);
        return serialize(wrapper);
    }

    public static JsonObject asJsonObject(ApiReferenceModel model) {
        JsonObject obj = new JsonObject();
        baseToJson(model, obj);
        artifactToJson(model, obj);
        obj.entrySet().removeIf(e -> e.getValue() == null);
        JsonObject methods = new JsonObject();
        List<ApiReferenceModel.ApiMethodOptionModel> options = model.getOptions();
        for (int i = 0; i < options.size(); i++) {
            ApiReferenceModel.ApiMethodOptionModel m = options.get(i);
            JsonObject jo = new JsonObject();
            jo.put("index", i);
            jo.put("signatures", new JsonArray(m.getSignatures()));
            if (m.getJavaType() != null) {
                jo.put("javaType", m.getJavaType());
            }
            if (m.isDeprecated()) {
                jo.put("deprecated", true);
            }
            if (m.isImportant()) {
                jo.put("important", true);
            }
            if (m.getDescription() != null) {
                jo.put("description", m.getDescription());
            }
            if (!m.getExamples().isEmpty()) {
                jo.put("examples", new JsonArray(m.getExamples()));
            }
            methods.put(m.getName(), jo);
        }
        obj.put("methods", methods);
        JsonObject wrapper = new JsonObject();
        wrapper.put("api", obj);
        return wrapper;
    }

    public static String createParameterJsonSchema(EipModel model) {
        JsonObject wrapper = asJsonObject(model);
        return serialize(wrapper);
    }

    public static JsonObject asJsonObject(EipModel model) {
        JsonObject obj = new JsonObject();
        baseToJson(model, obj);
        obj.put("abstract", model.isAbstractModel());
        obj.put("input", model.isInput());
        obj.put("output", model.isOutput());
        obj.entrySet().removeIf(e -> e.getValue() == null);
        JsonObject wrapper = new JsonObject();
        wrapper.put("model", obj);
        wrapper.put("properties", asJsonObject(model.getOptions()));
        if (!model.getExchangeProperties().isEmpty()) {
            wrapper.put("exchangeProperties", asJsonObject(model.getExchangeProperties()));
        }
        bodyTypesToJson(model, wrapper);
        return wrapper;
    }

    public static String createParameterJsonSchema(PojoBeanModel model) {
        JsonObject wrapper = asJsonObject(model);
        return serialize(wrapper);
    }

    public static JsonObject asJsonObject(PojoBeanModel model) {
        JsonObject obj = new JsonObject();
        baseToJson(model, obj);
        if (model.getInterfaceType() != null) {
            obj.put("interfaceType", model.getInterfaceType());
        }
        artifactToJson(model, obj);
        obj.entrySet().removeIf(e -> e.getValue() == null);
        JsonObject wrapper = new JsonObject();
        wrapper.put("bean", obj);
        wrapper.put("properties", asJsonObject(model.getOptions()));
        return wrapper;
    }

    public static LanguageModel generateLanguageModel(String json) {
        JsonObject obj = deserialize(json);
        return generateLanguageModel(obj);
    }

    public static LanguageModel generateLanguageModel(JsonObject obj) {
        JsonObject mobj = (JsonObject) obj.get("language");
        LanguageModel model = new LanguageModel();
        parseModel(mobj, model);
        model.setBodyTypes(parseBodyTypes(obj.getMap("bodyTypes")));
        model.setModelName(mobj.getString("modelName"));
        model.setModelJavaType(mobj.getString("modelJavaType"));
        parseArtifact(mobj, model);
        JsonObject mlprp = (JsonObject) obj.get("languageProperties");
        if (mlprp != null) {
            List<LanguageOptionModel> languageOptions = new ArrayList<>();
            for (Map.Entry<String, Object> entry : mlprp.entrySet()) {
                JsonObject mp = (JsonObject) entry.getValue();
                LanguageOptionModel option = new LanguageOptionModel();
                parseOption(mp, option, entry.getKey());
                languageOptions.add(option);
            }
            model.setLanguageOptions(languageOptions);
        }
        JsonObject mprp = (JsonObject) obj.get("properties");
        for (Map.Entry<String, Object> entry : mprp.entrySet()) {
            JsonObject mp = (JsonObject) entry.getValue();
            LanguageOptionModel option = new LanguageOptionModel();
            parseOption(mp, option, entry.getKey());
            model.addOption(option);
        }
        JsonObject mprf = (JsonObject) obj.get("functions");
        if (mprf != null) {
            for (Map.Entry<String, Object> entry : mprf.entrySet()) {
                JsonObject mp = (JsonObject) entry.getValue();
                LanguageModel.LanguageFunctionModel func = new LanguageModel.LanguageFunctionModel();
                parseFunction(mp, func, entry.getKey());
                model.addFunction(func);
            }
        }
        JsonObject mpro = (JsonObject) obj.get("operators");
        if (mpro != null) {
            for (Map.Entry<String, Object> entry : mpro.entrySet()) {
                JsonObject mp = (JsonObject) entry.getValue();
                LanguageModel.LanguageOperatorModel op = new LanguageModel.LanguageOperatorModel();
                parseOperator(mp, op, entry.getKey());
                model.addOperator(op);
            }
        }
        return model;
    }

    public static String createParameterJsonSchema(LanguageModel model) {
        JsonObject wrapper = asJsonObject(model);
        return serialize(wrapper);
    }

    public static JsonObject asJsonObject(LanguageModel model) {
        JsonObject obj = new JsonObject();
        baseToJson(model, obj);
        artifactToJson(model, obj);
        obj.put("modelName", model.getModelName());
        obj.put("modelJavaType", model.getModelJavaType());
        obj.entrySet().removeIf(e -> e.getValue() == null);
        JsonObject wrapper = new JsonObject();
        wrapper.put("language", obj);
        bodyTypesToJson(model, wrapper);
        // written as {} when the language has none, so a catalog without it reads as older than these options
        if (model.getLanguageOptions() != null) {
            wrapper.put("languageProperties", asJsonObject(model.getLanguageOptions()));
        }
        wrapper.put("properties", asJsonObject(model.getOptions()));
        final List<LanguageModel.LanguageFunctionModel> functions = model.getFunctions();
        if (!functions.isEmpty()) {
            wrapper.put("functions", asJsonObjectFunctions(functions));
        }
        final List<LanguageModel.LanguageOperatorModel> operators = model.getOperators();
        if (!operators.isEmpty()) {
            wrapper.put("operators", asJsonObjectOperators(operators));
        }
        return wrapper;
    }

    public static TransformerModel generateTransformerModel(String json) {
        JsonObject obj = deserialize(json);
        return generateTransformerModel(obj);
    }

    public static TransformerModel generateTransformerModel(JsonObject obj) {
        JsonObject mobj = (JsonObject) obj.get("transformer");
        TransformerModel model = new TransformerModel();
        parseModel(mobj, model);
        model.setFrom(mobj.getString("from"));
        model.setTo(mobj.getString("to"));
        parseArtifact(mobj, model);
        model.setBodyTypes(parseBodyTypes(obj.getMap("bodyTypes")));
        return model;
    }

    public static String createParameterJsonSchema(TransformerModel model) {
        JsonObject wrapper = asJsonObject(model);
        return serialize(wrapper);
    }

    public static JsonObject asJsonObject(TransformerModel model) {
        JsonObject obj = new JsonObject();
        baseToJson(model, obj);
        artifactToJson(model, obj);
        obj.put("from", model.getFrom());
        obj.put("to", model.getTo());
        obj.entrySet().removeIf(e -> e.getValue() == null);
        JsonObject wrapper = new JsonObject();
        wrapper.put("transformer", obj);
        bodyTypesToJson(model, wrapper);
        return wrapper;
    }

    public static DevConsoleModel generateDevConsoleModel(String json) {
        JsonObject obj = deserialize(json);
        return generateDevConsoleModel(obj);
    }

    public static DevConsoleModel generateDevConsoleModel(JsonObject obj) {
        JsonObject mobj = (JsonObject) obj.get("console");
        DevConsoleModel model = new DevConsoleModel();
        parseModel(mobj, model);
        model.setGroup(mobj.getString("group"));
        model.setReadOnly(mobj.getBooleanOrDefault("readOnly", true));
        parseArtifact(mobj, model);
        JsonObject options = (JsonObject) obj.get("options");
        if (options != null) {
            for (Map.Entry<String, Object> entry : options.entrySet()) {
                JsonObject mp = (JsonObject) entry.getValue();
                DevConsoleModel.DevConsoleOptionModel option = new DevConsoleModel.DevConsoleOptionModel();
                parseOption(mp, option, entry.getKey());
                model.addOption(option);
            }
        }
        model.setResponseSchema((JsonObject) obj.get("response"));
        return model;
    }

    public static String createParameterJsonSchema(DevConsoleModel model) {
        JsonObject wrapper = asJsonObject(model);
        return serialize(wrapper);
    }

    public static JsonObject asJsonObject(DevConsoleModel model) {
        JsonObject obj = new JsonObject();
        baseToJson(model, obj);
        artifactToJson(model, obj);
        obj.put("group", model.getGroup());
        obj.put("readOnly", model.isReadOnly());
        obj.entrySet().removeIf(e -> e.getValue() == null);
        JsonObject wrapper = new JsonObject();
        wrapper.put("console", obj);
        if (!model.getOptions().isEmpty()) {
            wrapper.put("options", asJsonObject(model.getOptions()));
        }
        if (model.getResponseSchema() != null) {
            wrapper.put("response", model.getResponseSchema());
        }
        return wrapper;
    }

    public static OtherModel generateOtherModel(String json) {
        JsonObject obj = deserialize(json);
        return generateOtherModel(obj);
    }

    public static OtherModel generateOtherModel(JsonObject obj) {
        JsonObject mobj = (JsonObject) obj.get("other");
        OtherModel model = new OtherModel();
        parseModel(mobj, model);
        parseArtifact(mobj, model);
        return model;
    }

    public static String createJsonSchema(OtherModel model) {
        JsonObject wrapper = asJsonObject(model);
        return serialize(wrapper);
    }

    public static JsonObject asJsonObject(OtherModel model) {
        JsonObject obj = new JsonObject();
        baseToJson(model, obj);
        artifactToJson(model, obj);
        obj.entrySet().removeIf(e -> e.getValue() == null);
        JsonObject wrapper = new JsonObject();
        wrapper.put("other", obj);
        return wrapper;
    }

    private static void baseToJson(BaseModel<?> model, JsonObject obj) {
        obj.put("kind", model.getKind());
        obj.put("name", model.getName());
        obj.put("title", model.getTitle());
        obj.put("description", model.getDescription());
        obj.put("deprecated", model.isDeprecated());
        obj.put("deprecatedSince", model.getDeprecatedSince());
        obj.put("deprecationNote", model.getDeprecationNote());
        obj.put("firstVersion", model.getFirstVersion());
        obj.put("label", model.getLabel());
        obj.put("javaType", model.getJavaType());
        if (model.getSupportLevel() != null) {
            obj.put("supportLevel", model.getSupportLevel().name());
        }
        if (model.isNativeSupported()) {
            obj.put("nativeSupported", model.isNativeSupported());
        }
        if (!model.getAliases().isEmpty()) {
            obj.put("aliases", model.getAliases());
        }
        if (!model.getMetadata().isEmpty()) {
            obj.put("metadata", model.getMetadata());
        }
    }

    private static void artifactToJson(ArtifactModel<?> model, JsonObject obj) {
        obj.put("groupId", model.getGroupId());
        obj.put("artifactId", model.getArtifactId());
        obj.put("version", model.getVersion());
    }

    private static void parseModel(JsonObject mobj, BaseModel<?> model) {
        model.setTitle(mobj.getString("title"));
        model.setName(mobj.getString("name"));
        model.setDescription(mobj.getString("description"));
        model.setFirstVersion(mobj.getString("firstVersion"));
        model.setLabel(mobj.getString("label"));
        model.setDeprecated(mobj.getBooleanOrDefault("deprecated", false));
        model.setDeprecatedSince(mobj.getString("deprecatedSince"));
        model.setDeprecationNote(mobj.getString("deprecationNote"));
        model.setJavaType(mobj.getString("javaType"));
        model.setSupportLevel(SupportLevel.safeValueOf(mobj.getString("supportLevel")));
        model.setNativeSupported(mobj.getBooleanOrDefault("nativeSupported", false));
        Collection<String> aliases = mobj.getCollection("aliases");
        if (aliases != null) {
            model.setAliases(aliases.stream().collect(Collectors.toList()));
        }
        model.setMetadata(mobj.getMapOrDefault("metadata", new JsonObject()));
    }

    /** The body types of a component, data format, language or EIP: one object per side (CAMEL-24961). */
    private static Map<String, BodyTypeModel> parseBodyTypes(JsonObject json) {
        Map<String, BodyTypeModel> answer = new LinkedHashMap<>();
        if (json == null) {
            return answer;
        }
        for (Map.Entry<String, Object> entry : json.entrySet()) {
            JsonObject side = (JsonObject) entry.getValue();
            BodyTypeModel bodyType = new BodyTypeModel();
            bodyType.setCarriers(stringList(side.getCollection("carriers")));
            bodyType.setJavaType(side.getString("javaType"));
            bodyType.setFormat(side.getString("format"));
            bodyType.setDependsOn(stringList(side.getCollection("dependsOn")));
            Collection<JsonObject> byOption = side.getCollection("byOption");
            if (byOption != null) {
                for (JsonObject when : byOption) {
                    BodyTypeModel.OptionBodyTypeModel option = new BodyTypeModel.OptionBodyTypeModel();
                    option.setOption(when.getString("option"));
                    option.setValue(when.getString("value"));
                    option.setCarriers(stringList(when.getCollection("carriers")));
                    option.setJavaType(when.getString("javaType"));
                    option.setJavaTypeOption(when.getString("javaTypeOption"));
                    bodyType.getByOption().add(option);
                }
            }
            bodyType.setFrom(side.getString("from"));
            bodyType.setJavaTypeOption(side.getString("javaTypeOption"));
            bodyType.setDescription(side.getString("description"));
            answer.put(entry.getKey(), bodyType);
        }
        return answer;
    }

    private static List<String> stringList(Collection<String> values) {
        return values != null ? new ArrayList<>(values) : new ArrayList<>();
    }

    /** The body types as a section of their own, next to the options, so each side is a line of the catalog. */
    private static void bodyTypesToJson(BaseModel<?> model, JsonObject wrapper) {
        if (model.getBodyTypes().isEmpty()) {
            return;
        }
        wrapper.put("bodyTypes", asJsonObjectBodyTypes(model.getBodyTypes()));
    }

    /**
     * The body types of a component, data format, language or EIP as the catalog has them: an object per side, with the
     * carriers, the Java type, the format, the options it depends on, the body for other option values, the side of
     * another model the body comes from, the option that names its Java type and the description (CAMEL-24961).
     */
    public static JsonObject asJsonObjectBodyTypes(Map<String, BodyTypeModel> bodyTypes) {
        JsonObject json = new JsonObject();
        for (Map.Entry<String, BodyTypeModel> entry : bodyTypes.entrySet()) {
            BodyTypeModel bodyType = entry.getValue();
            JsonObject side = new JsonObject();
            if (bodyType.getFrom() == null || !bodyType.getCarriers().isEmpty()) {
                side.put("carriers", bodyType.getCarriers());
            }
            side.put("javaType", bodyType.getJavaType());
            side.put("format", bodyType.getFormat());
            if (!bodyType.getDependsOn().isEmpty()) {
                side.put("dependsOn", bodyType.getDependsOn());
            }
            if (!bodyType.getByOption().isEmpty()) {
                JsonArray byOption = new JsonArray();
                for (BodyTypeModel.OptionBodyTypeModel option : bodyType.getByOption()) {
                    JsonObject when = new JsonObject();
                    when.put("option", option.getOption());
                    when.put("value", option.getValue());
                    when.put("carriers", option.getCarriers());
                    when.put("javaType", option.getJavaType());
                    when.put("javaTypeOption", option.getJavaTypeOption());
                    when.entrySet().removeIf(e -> e.getValue() == null);
                    byOption.add(when);
                }
                side.put("byOption", byOption);
            }
            side.put("from", bodyType.getFrom());
            side.put("javaTypeOption", bodyType.getJavaTypeOption());
            side.put("description", bodyType.getDescription());
            side.entrySet().removeIf(e -> e.getValue() == null);
            json.put(entry.getKey(), side);
        }
        return json;
    }

    private static void parseOption(JsonObject mp, BaseOptionModel option, String name) {
        option.setName(name);
        Integer idx = mp.getInteger("index");
        if (idx != null) {
            option.setIndex(idx);
        }
        option.setKind(mp.getString("kind"));
        option.setDisplayName(mp.getString("displayName"));
        option.setGroup(mp.getString("group"));
        option.setLabel(mp.getString("label"));
        option.setRequired(mp.getBooleanOrDefault("required", false));
        option.setType(mp.getString("type"));
        option.setJavaType(mp.getString("javaType"));
        option.setEnums(asStringList(mp.getCollection("enum")));
        option.setOneOfs(asStringList(mp.getCollection("oneOf")));
        option.setPrefix(mp.getString("prefix"));
        option.setOptionalPrefix(mp.getString("optionalPrefix"));
        option.setMultiValue(mp.getBooleanOrDefault("multiValue", false));
        option.setMultiEnum(mp.getBooleanOrDefault("multiEnum", false));
        option.setDeprecated(mp.getBooleanOrDefault("deprecated", false));
        option.setAutowired(mp.getBooleanOrDefault("autowired", false));
        option.setDeprecationNote(mp.getString("deprecationNote"));
        option.setSecret(mp.getBooleanOrDefault("secret", false));
        option.setSecurity(mp.getString(SECURITY));
        option.setInsecureValue(mp.getString(INSECURE_VALUE));
        option.setDefaultValue(mp.get("defaultValue"));
        option.setAsPredicate(mp.getBooleanOrDefault("asPredicate", false));
        option.setConfigurationClass(mp.getString("configurationClass"));
        option.setConfigurationField(mp.getString("configurationField"));
        option.setDescription(mp.getString("description"));
        option.setGetterMethod(mp.getString("getterMethod"));
        option.setSetterMethod(mp.getString("setterMethod"));
        option.setSupportFileReference(mp.getBooleanOrDefault("supportFileReference", false));
        option.setLargeInput(mp.getBooleanOrDefault("largeInput", false));
        option.setSupportSimpleExpression(mp.getBooleanOrDefault("supportSimpleExpression", false));
        option.setSimpleExpressionProducerOnly(mp.getBooleanOrDefault("simpleExpressionProducerOnly", false));
        option.setInputLanguage(mp.getString("inputLanguage"));
        option.setImportant(mp.getBooleanOrDefault("important", false));
        option.setEndpointIdentity(mp.getBooleanOrDefault("endpointIdentity", false));
    }

    private static void parseGroup(JsonObject mp, MainGroupModel option) {
        option.setName(mp.getString("name"));
        option.setDescription(mp.getString("description"));
        option.setSourceType(mp.getString("sourceType"));
    }

    private static void parseGroup(JsonObject mp, JBangGroupModel option) {
        option.setName(mp.getString("name"));
        option.setDescription(mp.getString("description"));
        option.setSourceType(mp.getString("sourceType"));
    }

    private static void parseFunction(JsonObject mp, LanguageModel.LanguageFunctionModel func, String name) {
        func.setName(name);
        func.setConstantName(name);
        Integer idx = mp.getInteger("index");
        if (idx != null) {
            func.setIndex(idx);
        }
        func.setKind(mp.getString("kind"));
        func.setDisplayName(mp.getString("displayName"));
        func.setGroup(mp.getString("group"));
        func.setLabel(mp.getString("label"));
        func.setRequired(mp.getBooleanOrDefault("required", false));
        func.setJavaType(mp.getString("javaType"));
        func.setPrefix(mp.getString("prefix"));
        func.setDeprecated(mp.getBooleanOrDefault("deprecated", false));
        func.setDeprecationNote(mp.getString("deprecationNote"));
        func.setDescription(mp.getString("description"));
        func.setOgnl(mp.getBoolean("ognl"));
        func.setSuffix(mp.getString("suffix"));
        // parse params array
        Object paramsObj = mp.get("params");
        if (paramsObj instanceof JsonArray paramsArr) {
            for (Object p : paramsArr) {
                if (p instanceof JsonObject po) {
                    LanguageModel.FunctionParamModel param = new LanguageModel.FunctionParamModel();
                    param.setName(po.getString("name"));
                    param.setJavaType(po.getString("javaType"));
                    param.setRequired(po.getBooleanOrDefault("required", false));
                    param.setDefaultValue(po.getString("defaultValue"));
                    param.setDescription(po.getString("description"));
                    func.addParam(param);
                }
            }
        }
        // parse examples array
        Object examplesObj = mp.get("examples");
        if (examplesObj instanceof JsonArray examplesArr) {
            for (Object e : examplesArr) {
                if (e instanceof String s) {
                    func.addExample(s);
                }
            }
        }
    }

    private static void parseOperator(JsonObject mp, LanguageModel.LanguageOperatorModel op, String name) {
        op.setName(name);
        op.setConstantName(name);
        Integer idx = mp.getInteger("index");
        if (idx != null) {
            op.setIndex(idx);
        }
        op.setKind(mp.getString("kind"));
        op.setDisplayName(mp.getString("displayName"));
        op.setGroup(mp.getString("group"));
        op.setLabel(mp.getString("label"));
        op.setJavaType(mp.getString("javaType"));
        op.setDeprecated(mp.getBooleanOrDefault("deprecated", false));
        op.setDeprecationNote(mp.getString("deprecationNote"));
        op.setDescription(mp.getString("description"));
        op.setOperatorKind(mp.getString("operatorKind"));
        op.setOperatorSyntax(mp.getString("operatorSyntax"));
        Integer prec = mp.getInteger("precedence");
        if (prec != null) {
            op.setPrecedence(prec);
        }
        Object examplesObj = mp.get("examples");
        if (examplesObj instanceof JsonArray examplesArr) {
            for (Object e : examplesArr) {
                if (e instanceof String s) {
                    op.addExample(s);
                }
            }
        }
    }

    public static JsonObject asJsonObject(List<? extends BaseOptionModel> options) {
        JsonObject json = new JsonObject();
        for (int i = 0; i < options.size(); i++) {
            var o = options.get(i);
            o.setIndex(i);
            json.put(o.getName(), asJsonObject(o));
        }
        return json;
    }

    public static JsonObject asJsonObjectFunctions(List<LanguageModel.LanguageFunctionModel> options) {
        JsonObject json = new JsonObject();
        for (int i = 0; i < options.size(); i++) {
            var o = options.get(i);
            o.setIndex(i);
            JsonObject jo = asJsonObject(o);
            jo.put("ognl", o.isOgnl());
            if (o.getPrefix() != null) {
                jo.put("prefix", o.getPrefix());
            }
            if (o.getSuffix() != null) {
                jo.put("suffix", o.getSuffix());
            }
            if (!o.getParams().isEmpty()) {
                JsonArray paramsArr = new JsonArray();
                for (LanguageModel.FunctionParamModel p : o.getParams()) {
                    JsonObject po = new JsonObject();
                    po.put("name", p.getName());
                    if (p.getJavaType() != null) {
                        po.put("javaType", p.getJavaType());
                    }
                    po.put("required", p.isRequired());
                    if (p.getDefaultValue() != null) {
                        po.put("defaultValue", p.getDefaultValue());
                    }
                    if (p.getDescription() != null) {
                        po.put("description", p.getDescription());
                    }
                    paramsArr.add(po);
                }
                jo.put("params", paramsArr);
            }
            if (!o.getExamples().isEmpty()) {
                jo.put("examples", new JsonArray(o.getExamples()));
            }
            json.put(o.getName(), jo);
        }
        return json;
    }

    public static JsonObject asJsonObjectOperators(List<LanguageModel.LanguageOperatorModel> options) {
        JsonObject json = new JsonObject();
        for (int i = 0; i < options.size(); i++) {
            var o = options.get(i);
            o.setIndex(i);
            JsonObject jo = asJsonObject(o);
            if (o.getOperatorKind() != null) {
                jo.put("operatorKind", o.getOperatorKind());
            }
            if (o.getOperatorSyntax() != null) {
                jo.put("operatorSyntax", o.getOperatorSyntax());
            }
            jo.put("precedence", o.getPrecedence());
            if (!o.getExamples().isEmpty()) {
                jo.put("examples", new JsonArray(o.getExamples()));
            }
            json.put(o.getName(), jo);
        }
        return json;
    }

    public static JsonObject apiModelAsJsonObject(Collection<ApiModel> model, boolean options) {
        JsonObject root = new JsonObject();
        model.forEach(a -> {
            JsonObject json = new JsonObject();
            root.put(a.getName(), json);
            if (!options) {
                // lets be less verbose and only output these details for the api summary and not when we have all options included
                json.put("consumerOnly", a.isConsumerOnly());
                json.put("producerOnly", a.isProducerOnly());
                if (a.getDescription() != null) {
                    json.put("description", a.getDescription());
                }
                if (!a.getAliases().isEmpty()) {
                    json.put("aliases", new JsonArray(a.getAliases()));
                }
            }
            Map<String, JsonObject> methods = new TreeMap<>();
            json.put("methods", methods);
            a.getMethods().forEach(m -> {
                JsonObject mJson = new JsonObject();
                if (!options) {
                    // lets be less verbose and only output these details for the api summary and not when we have all options included
                    if (m.getDescription() != null) {
                        mJson.put("description", m.getDescription());
                    }
                    if (!m.getSignatures().isEmpty()) {
                        mJson.put("signatures", new JsonArray(m.getSignatures()));
                    }
                }
                if (options) {
                    mJson.put("properties", asJsonObject(m.getOptions()));
                }
                methods.put(m.getName(), mJson);
            });
        });
        return root;
    }

    public static JsonObject asJsonObject(BaseOptionModel option) {
        JsonObject prop = new JsonObject();
        prop.put("index", option.getIndex());
        prop.put("kind", option.getKind());
        prop.put("displayName", option.getDisplayName());
        prop.put("group", option.getGroup());
        prop.put("label", option.getLabel());
        prop.put("required", option.isRequired());
        prop.put("type", option.getType());
        prop.put("javaType", option.getJavaType());
        prop.put("enum", option.getEnums());
        if (option.isMultiEnum()) {
            // only include if supported to not regen all files
            prop.put("multiEnum", true);
        }
        prop.put("oneOf", option.getOneOfs());
        prop.put("prefix", option.getPrefix());
        prop.put("optionalPrefix", option.getOptionalPrefix());
        prop.put("multiValue", option.isMultiValue());
        prop.put("deprecated", option.isDeprecated());
        if (!Strings.isNullOrEmpty(option.getDeprecationNote())) {
            // only include if there is a note: the annotation default is an empty string
            prop.put("deprecationNote", option.getDeprecationNote());
        }
        prop.put("autowired", option.isAutowired());
        prop.put("secret", option.isSecret());
        if (!Strings.isNullOrEmpty(option.getSecurity())) {
            prop.put(SECURITY, option.getSecurity());
        }
        if (!Strings.isNullOrEmpty(option.getInsecureValue())) {
            prop.put(INSECURE_VALUE, option.getInsecureValue());
        }
        if (option.getDefaultValue() != null) {
            prop.put("defaultValue", option.resolveDefaultValue());
        }
        if (option.isSupportFileReference()) {
            // only include if supported to not regen all files
            prop.put("supportFileReference", option.isSupportFileReference());
        }
        if (option.isLargeInput()) {
            // only include if supported to not regen all files
            prop.put("largeInput", option.isLargeInput());
        }
        if (option.isSupportSimpleExpression()) {
            // only include if supported to not regen all files
            prop.put("supportSimpleExpression", option.isSupportSimpleExpression());
        }
        if (option.isSimpleExpressionProducerOnly()) {
            // only include if supported to not regen all files
            prop.put("simpleExpressionProducerOnly", option.isSimpleExpressionProducerOnly());
        }
        if (!Strings.isNullOrEmpty(option.getInputLanguage())) {
            // only include if supported to not regen all files
            prop.put("inputLanguage", option.getInputLanguage());
        }
        if (option.isImportant()) {
            // only include if supported to not regen all files
            prop.put("important", option.isImportant());
        }
        if (option.isEndpointIdentity()) {
            // only include if supported to not regen all files
            prop.put("endpointIdentity", option.isEndpointIdentity());
        }
        prop.put("asPredicate", option.isAsPredicate());
        prop.put("configurationClass", option.getConfigurationClass());
        prop.put("configurationField", option.getConfigurationField());
        prop.put("description", option.getDescription());
        prop.put("getterMethod", option.getGetterMethod());
        prop.put("setterMethod", option.getSetterMethod());
        if (option instanceof ComponentModel.ApiOptionModel) {
            prop.put("optional", ((ComponentModel.ApiOptionModel) option).isOptional());
        } else if (option instanceof ComponentModel.EndpointHeaderModel) {
            prop.put("constantName", ((ComponentModel.EndpointHeaderModel) option).getConstantName());
        }
        prop.entrySet().removeIf(e -> e.getValue() == null);
        prop.remove("prefix", "");
        prop.remove("optionalPrefix", "");
        prop.remove("defaultValue", "");
        prop.remove("multiValue", Boolean.FALSE);
        prop.remove("asPredicate", Boolean.FALSE);
        return prop;
    }

    public static MainModel generateMainModel(String json) {
        JsonObject obj = deserialize(json);
        return generateMainModel(obj);
    }

    public static MainModel generateMainModel(JsonObject obj) {
        MainModel model = new MainModel();
        JsonArray mgrp = (JsonArray) obj.get("groups");
        for (Object entry : mgrp) {
            JsonObject mg = (JsonObject) entry;
            MainGroupModel group = new MainGroupModel();
            parseGroup(mg, group);
            model.addGroup(group);
        }
        JsonArray mprp = (JsonArray) obj.get("properties");
        for (Object entry : mprp) {
            JsonObject mp = (JsonObject) entry;
            MainOptionModel option = new MainOptionModel();
            parseOption(mp, option, mp.getString("name"));
            option.setSourceType(mp.getString("sourceType"));
            model.addOption(option);
        }
        return model;
    }

    public static JBangModel generateJBangModel(String json) {
        JsonObject obj = deserialize(json);
        return generateJBangModel(obj);
    }

    public static JBangModel generateJBangModel(JsonObject obj) {
        JBangModel model = new JBangModel();
        JsonArray mgrp = (JsonArray) obj.get("groups");
        for (Object entry : mgrp) {
            JsonObject mg = (JsonObject) entry;
            JBangGroupModel group = new JBangGroupModel();
            parseGroup(mg, group);
            model.addGroup(group);
        }
        JsonArray mprp = (JsonArray) obj.get("properties");
        for (Object entry : mprp) {
            JsonObject mp = (JsonObject) entry;
            JBangOptionModel option = new JBangOptionModel();
            parseOption(mp, option, mp.getString("name"));
            option.setSourceType(mp.getString("sourceType"));
            model.addOption(option);
        }
        return model;
    }

    public static JsonObject asJsonObject(MainModel model) {
        return asGroupedOptionsJson(
                model.getGroups(), MainGroupModel::getName, MainGroupModel::getDescription, MainGroupModel::getSourceType,
                model.getOptions(), MainOptionModel::getSourceType);
    }

    public static JsonObject asJsonObject(JBangModel model) {
        return asGroupedOptionsJson(
                model.getGroups(), JBangGroupModel::getName, JBangGroupModel::getDescription, JBangGroupModel::getSourceType,
                model.getOptions(), JBangOptionModel::getSourceType);
    }

    private static <G, O extends BaseOptionModel> JsonObject asGroupedOptionsJson(
            List<G> groups,
            Function<G, String> groupName,
            Function<G, String> groupDescription,
            Function<G, String> groupSourceType,
            List<O> options,
            Function<O, String> optionSourceType) {

        JsonObject json = new JsonObject();
        JsonArray groupsArr = new JsonArray();
        for (G group : groups) {
            JsonObject j = new JsonObject();
            j.put("name", groupName.apply(group));
            putIfNotNull(j, "description", groupDescription.apply(group));
            putIfNotNull(j, "sourceType", groupSourceType.apply(group));
            groupsArr.add(j);
        }
        json.put("groups", groupsArr);
        JsonArray props = new JsonArray();
        for (O prop : options) {
            JsonObject j = new JsonObject();
            j.put("name", prop.getName());
            j.put("required", prop.isRequired());
            putIfNotNull(j, "description", prop.getDescription());
            putIfNotNull(j, "group", prop.getGroup());
            putIfNotNull(j, "label", prop.getLabel());
            putIfNotNull(j, "sourceType", optionSourceType.apply(prop));
            j.put("type", prop.getType());
            j.put("javaType", prop.getJavaType());
            putIfNotNull(j, "defaultValue", prop.getDefaultValue() != null ? prop.resolveDefaultValue() : null);
            j.put("secret", prop.isSecret());
            putIfNotEmpty(j, SECURITY, prop.getSecurity());
            putIfNotEmpty(j, INSECURE_VALUE, prop.getInsecureValue());
            putIfNotNull(j, "enum", prop.getEnums());
            if (prop.isDeprecated()) {
                j.put("deprecated", true);
            }
            if (prop.isAutowired()) {
                j.put("autowired", true);
            }
            props.add(j);
        }
        json.put("properties", props);
        return json;
    }

    private static void putIfNotNull(JsonObject obj, String key, Object value) {
        if (value != null) {
            obj.put(key, value);
        }
    }

    private static void putIfNotEmpty(JsonObject obj, String key, String value) {
        if (!Strings.isNullOrEmpty(value)) {
            obj.put(key, value);
        }
    }

    public static JsonObject asJsonObject(ReleaseModel model) {
        JsonObject json = new JsonObject();
        json.put("version", model.getVersion());
        json.put("date", model.getDate());
        if (model.getEol() != null) {
            json.put("eol", model.getEol());
        }
        if (model.getKind() != null) {
            json.put("kind", model.getKind());
        }
        if (model.getJdk() != null) {
            json.put("jdk", model.getJdk());
        }
        return json;
    }

    public static ReleaseModel generateReleaseModel(JsonObject obj) {
        ReleaseModel model = new ReleaseModel();
        model.setVersion(obj.getString("version"));
        model.setDate(obj.getString("date"));
        model.setEol(obj.getString("eol"));
        model.setKind(obj.getString("kind"));
        model.setJdk(obj.getString("jdk"));
        return model;
    }

    public static JsonObject asJsonObject(SecurityAdvisoryModel model) {
        JsonObject json = new JsonObject();
        json.put("cve", model.getCve());
        if (model.getDate() != null) {
            json.put("date", model.getDate());
        }
        if (model.getSeverity() != null) {
            json.put("severity", model.getSeverity());
        }
        if (model.getSummary() != null) {
            json.put("summary", model.getSummary());
        }
        if (model.getAffected() != null) {
            json.put("affected", model.getAffected());
        }
        if (model.getFixed() != null) {
            json.put("fixed", model.getFixed());
        }
        if (model.getMitigation() != null) {
            json.put("mitigation", model.getMitigation());
        }
        if (model.getUrl() != null) {
            json.put("url", model.getUrl());
        }
        if (model.getComponents() != null && !model.getComponents().isEmpty()) {
            json.put("components", new JsonArray(model.getComponents()));
        }
        return json;
    }

    public static SecurityAdvisoryModel generateSecurityAdvisoryModel(JsonObject obj) {
        SecurityAdvisoryModel model = new SecurityAdvisoryModel();
        model.setCve(obj.getString("cve"));
        model.setDate(obj.getString("date"));
        model.setSeverity(obj.getString("severity"));
        model.setSummary(obj.getString("summary"));
        model.setAffected(obj.getString("affected"));
        model.setFixed(obj.getString("fixed"));
        model.setMitigation(obj.getString("mitigation"));
        model.setUrl(obj.getString("url"));
        JsonArray components = (JsonArray) obj.get("components");
        if (components != null) {
            for (Object component : components) {
                model.getComponents().add(String.valueOf(component));
            }
        }
        return model;
    }

    public static JsonObject asJsonObject(UpgradeGuideEntryModel model) {
        JsonObject json = new JsonObject();
        putIfNotEmpty(json, "id", model.getId());
        putIfNotEmpty(json, "change", model.getChange());
        putIfNotEmpty(json, "guide", model.getGuide());
        putIfNotEmpty(json, "from", model.getFrom());
        putIfNotEmpty(json, "to", model.getTo());
        putIfNotEmpty(json, "title", model.getTitle());
        putIfNotEmpty(json, "group", model.getGroup());
        if (!model.getComponents().isEmpty()) {
            json.put("components", new JsonArray(model.getComponents()));
        }
        if (!model.getEips().isEmpty()) {
            json.put("eips", new JsonArray(model.getEips()));
        }
        putIfNotEmpty(json, "kind", model.getKind());
        putIfNotEmpty(json, "impact", model.getImpact());
        json.put("breaking", model.isBreaking());
        putIfNotEmpty(json, "summary", model.getSummary());
        putIfNotEmpty(json, "text", model.getText());
        putIfNotEmpty(json, "url", model.getUrl());
        return json;
    }

    public static UpgradeGuideEntryModel generateUpgradeGuideEntryModel(JsonObject obj) {
        UpgradeGuideEntryModel model = new UpgradeGuideEntryModel();
        model.setId(obj.getString("id"));
        model.setChange(obj.getString("change"));
        model.setGuide(obj.getString("guide"));
        model.setFrom(obj.getString("from"));
        model.setTo(obj.getString("to"));
        model.setTitle(obj.getString("title"));
        model.setGroup(obj.getString("group"));
        addStrings(obj, "components", model.getComponents());
        addStrings(obj, "eips", model.getEips());
        model.setKind(obj.getString("kind"));
        model.setImpact(obj.getString("impact"));
        model.setBreaking(obj.getBooleanOrDefault("breaking", false));
        model.setSummary(obj.getString("summary"));
        model.setText(obj.getString("text"));
        model.setUrl(obj.getString("url"));
        return model;
    }

    private static void addStrings(JsonObject obj, String key, List<String> target) {
        JsonArray arr = (JsonArray) obj.get(key);
        if (arr != null) {
            for (Object o : arr) {
                target.add(String.valueOf(o));
            }
        }
    }

    public static String createJsonSchema(MainModel model) {
        JsonObject wrapper = asJsonObject(model);
        return serialize(wrapper);
    }

    public static String createJsonSchema(JBangModel model) {
        JsonObject wrapper = asJsonObject(model);
        return serialize(wrapper);
    }

    // JBangCommandModel serialization/deserialization

    public static JBangCommandModel generateJBangCommandModel(String json) {
        JsonObject obj = deserialize(json);
        return generateJBangCommandModel(obj);
    }

    public static JBangCommandModel generateJBangCommandModel(JsonObject obj) {
        JBangCommandModel model = new JBangCommandModel();
        JsonArray commands = (JsonArray) obj.get("commands");
        if (commands != null) {
            for (Object entry : commands) {
                JsonObject cmdObj = (JsonObject) entry;
                JBangCommand command = parseJBangCommand(cmdObj);
                model.addCommand(command);
            }
        }
        return model;
    }

    private static JBangCommand parseJBangCommand(JsonObject obj) {
        JBangCommand command = new JBangCommand();
        command.setName(obj.getString("name"));
        command.setFullName(obj.getString("fullName"));
        command.setDescription(obj.getString("description"));
        command.setDeprecated(obj.getBooleanOrDefault("deprecated", false));
        command.setDeprecationNote(obj.getString("deprecationNote"));
        command.setSourceClass(obj.getString("sourceClass"));
        command.setExamples(obj.getString("examples"));
        command.setPlugin(obj.getString("plugin"));
        command.setGroup(obj.getString("group"));
        command.setOrder(obj.getInteger("order"));
        command.setNotes(obj.getString("notes"));

        JsonArray arguments = (JsonArray) obj.get("arguments");
        if (arguments != null) {
            for (Object argEntry : arguments) {
                JsonObject argObj = (JsonObject) argEntry;
                JBangCommandArgument argument = new JBangCommandArgument();
                argument.setName(argObj.getString("name"));
                argument.setDescription(argObj.getString("description"));
                argument.setRequired(argObj.getBooleanOrDefault("required", false));
                argument.setMany(argObj.getBooleanOrDefault("many", false));
                command.addArgument(argument);
            }
        }

        JsonArray options = (JsonArray) obj.get("options");
        if (options != null) {
            for (Object optEntry : options) {
                JsonObject optObj = (JsonObject) optEntry;
                JBangCommandOption option = parseJBangCommandOption(optObj);
                command.addOption(option);
            }
        }

        JsonArray subcommands = (JsonArray) obj.get("subcommands");
        if (subcommands != null) {
            for (Object subEntry : subcommands) {
                JsonObject subObj = (JsonObject) subEntry;
                JBangCommand subcommand = parseJBangCommand(subObj);
                command.addSubcommand(subcommand);
            }
        }

        return command;
    }

    private static JBangCommandOption parseJBangCommandOption(JsonObject obj) {
        JBangCommandOption option = new JBangCommandOption();
        option.setNames(obj.getString("names"));
        option.setDescription(obj.getString("description"));
        option.setDefaultValue(obj.get("defaultValue"));
        option.setJavaType(obj.getString("javaType"));
        option.setType(obj.getString("type"));
        option.setRequired(obj.getBooleanOrDefault("required", false));
        option.setDeprecated(obj.getBooleanOrDefault("deprecated", false));
        option.setDeprecationNote(obj.getString("deprecationNote"));
        option.setHidden(obj.getBooleanOrDefault("hidden", false));
        option.setParamLabel(obj.getString("paramLabel"));
        option.setEnums(asStringList(obj.getCollection("enum")));
        return option;
    }

    public static JsonObject asJsonObject(JBangCommandModel model) {
        JsonObject json = new JsonObject();
        JsonArray commands = new JsonArray();
        for (JBangCommand cmd : model.getCommands()) {
            commands.add(asJsonObject(cmd));
        }
        json.put("commands", commands);
        return json;
    }

    private static JsonObject asJsonObject(JBangCommand cmd) {
        JsonObject json = new JsonObject();
        json.put("name", cmd.getName());
        if (cmd.getFullName() != null) {
            json.put("fullName", cmd.getFullName());
        }
        if (cmd.getDescription() != null) {
            json.put("description", cmd.getDescription());
        }
        if (cmd.isDeprecated()) {
            json.put("deprecated", true);
        }
        if (cmd.getDeprecationNote() != null) {
            json.put("deprecationNote", cmd.getDeprecationNote());
        }
        if (cmd.getSourceClass() != null) {
            json.put("sourceClass", cmd.getSourceClass());
        }
        if (cmd.getExamples() != null) {
            json.put("examples", cmd.getExamples());
        }
        if (cmd.getPlugin() != null) {
            json.put("plugin", cmd.getPlugin());
        }
        if (cmd.getGroup() != null) {
            json.put("group", cmd.getGroup());
        }
        if (cmd.getOrder() != null) {
            json.put("order", cmd.getOrder());
        }
        if (cmd.getNotes() != null) {
            json.put("notes", cmd.getNotes());
        }

        if (cmd.hasArguments()) {
            JsonArray arguments = new JsonArray();
            for (JBangCommandArgument arg : cmd.getArguments()) {
                JsonObject argument = new JsonObject();
                argument.put("name", arg.getName());
                if (arg.getDescription() != null) {
                    argument.put("description", arg.getDescription());
                }
                if (arg.isRequired()) {
                    argument.put("required", true);
                }
                if (arg.isMany()) {
                    argument.put("many", true);
                }
                arguments.add(argument);
            }
            json.put("arguments", arguments);
        }

        if (cmd.hasOptions()) {
            JsonArray options = new JsonArray();
            for (JBangCommandOption opt : cmd.getOptions()) {
                options.add(asJsonObject(opt));
            }
            json.put("options", options);
        }

        if (cmd.hasSubcommands()) {
            JsonArray subcommands = new JsonArray();
            for (JBangCommand sub : cmd.getSubcommands()) {
                subcommands.add(asJsonObject(sub));
            }
            json.put("subcommands", subcommands);
        }

        return json;
    }

    private static JsonObject asJsonObject(JBangCommandOption opt) {
        JsonObject json = new JsonObject();
        json.put("names", opt.getNames());
        if (opt.getDescription() != null) {
            json.put("description", opt.getDescription());
        }
        if (opt.getDefaultValue() != null) {
            json.put("defaultValue", opt.getDefaultValue());
        }
        if (opt.getJavaType() != null) {
            json.put("javaType", opt.getJavaType());
        }
        if (opt.getType() != null) {
            json.put("type", opt.getType());
        }
        if (opt.isRequired()) {
            json.put("required", true);
        }
        if (opt.isDeprecated()) {
            json.put("deprecated", true);
        }
        if (opt.getDeprecationNote() != null) {
            json.put("deprecationNote", opt.getDeprecationNote());
        }
        if (opt.isHidden()) {
            json.put("hidden", true);
        }
        if (opt.getParamLabel() != null) {
            json.put("paramLabel", opt.getParamLabel());
        }
        if (opt.getEnums() != null && !opt.getEnums().isEmpty()) {
            json.put("enum", opt.getEnums());
        }
        return json;
    }

    public static String createJsonSchema(JBangCommandModel model) {
        JsonObject wrapper = asJsonObject(model);
        return serialize(wrapper);
    }

    public static JsonObject deserialize(String json) {
        try {
            return (JsonObject) Jsoner.deserialize(json);
        } catch (Exception e) {
            // wrap parsing exceptions as runtime
            throw new RuntimeException("Cannot parse json", e);
        }
    }

    public static String serialize(Object json) {
        return Jsoner.prettyPrint(Jsoner.serialize(json), 2, 2);
    }

    protected static List<String> asStringList(Collection<?> col) {
        if (col != null) {
            return col.stream().map(Object::toString).collect(Collectors.toList());
        } else {
            return null;
        }
    }
}
