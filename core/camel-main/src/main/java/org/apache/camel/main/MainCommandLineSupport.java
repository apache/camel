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
package org.apache.camel.main;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import org.apache.camel.CamelConfiguration;
import org.apache.camel.CamelContext;
import org.apache.camel.spi.LoadablePropertiesSource;
import org.apache.camel.spi.PropertiesComponent;
import org.apache.camel.util.OrderedProperties;

/**
 * Support for command line arguments to Camel main.
 */
public abstract class MainCommandLineSupport extends MainSupport {

    protected final List<Option> options = new ArrayList<>();
    protected Properties argumentProperties;
    private volatile boolean initOptionsDone;

    @SafeVarargs
    public MainCommandLineSupport(Class<? extends CamelConfiguration>... configurationClasses) {
        super(configurationClasses);
    }

    public MainCommandLineSupport() {
    }

    public Properties getArgumentProperties() {
        return argumentProperties;
    }

    /**
     * Sets command line argument as properties for the properties component.
     */
    public void setArgumentProperties(Properties argumentProperties) {
        this.argumentProperties = argumentProperties;
    }

    /**
     * Sets command line argument as properties for the properties component.
     */
    public void setArgumentProperties(Map<String, Object> initialProperties) {
        this.argumentProperties = new OrderedProperties();
        this.argumentProperties.putAll(initialProperties);
    }

    /**
     * Adds a property (command line) for the properties component.
     *
     * @param key   the property key
     * @param value the property value
     */
    public void addArgumentProperty(String key, String value) {
        if (this.argumentProperties == null) {
            this.argumentProperties = new OrderedProperties();
        }
        this.argumentProperties.put(key, value);
    }

    protected void initOptions() {
        if (initOptionsDone) {
            return;
        }
        addInitialOptions();
        initOptionsDone = true;
    }

    protected void addInitialOptions() {
        addOption(new Option("h", "help", "Displays the help screen") {
            protected void doProcess(String arg, LinkedList<String> remainingArgs) {
                showOptions();
                completed();
            }
        });
        addOption(new ParameterOption(
                "r", "routers",
                "Sets the router builder classes which will be loaded while starting the camel context",
                "routerBuilderClasses") {
            @Override
            protected void doProcess(String arg, String parameter, LinkedList<String> remainingArgs) {
                configure().setRoutesBuilderClasses(parameter);
            }
        });
        addOption(new ParameterOption(
                "d", "duration",
                "Sets the time duration (seconds) that the application will run for before terminating.",
                "duration") {
            protected void doProcess(String arg, String parameter, LinkedList<String> remainingArgs) {
                // skip second marker to be backwards compatible
                if (parameter.endsWith("s") || parameter.endsWith("S")) {
                    parameter = parameter.substring(0, parameter.length() - 1);
                }
                configure().setDurationMaxSeconds(Integer.parseInt(parameter));
            }
        });
        addOption(new ParameterOption(
                "dm", "durationMaxMessages",
                "Sets the duration of maximum number of messages that the application will process before terminating.",
                "durationMaxMessages") {
            protected void doProcess(String arg, String parameter, LinkedList<String> remainingArgs) {
                configure().setDurationMaxMessages(Integer.parseInt(parameter));
            }
        });
        addOption(new ParameterOption(
                "di", "durationIdle",
                "Sets the idle time duration (seconds) duration that the application can be idle before terminating.",
                "durationIdle") {
            protected void doProcess(String arg, String parameter, LinkedList<String> remainingArgs) {
                // skip second marker to be backwards compatible
                if (parameter.endsWith("s") || parameter.endsWith("S")) {
                    parameter = parameter.substring(0, parameter.length() - 1);
                }
                configure().setDurationMaxIdleSeconds(Integer.parseInt(parameter));
            }
        });
        addOption(new Option("t", "trace", "Enables tracing") {
            protected void doProcess(String arg, LinkedList<String> remainingArgs) {
                enableTrace();
            }
        });
        addOption(new Option("ts", "traceStandby", "Enables tracing standby") {
            protected void doProcess(String arg, LinkedList<String> remainingArgs) {
                enableTraceStandby();
            }
        });
        addOption(new ParameterOption(
                "e", "exitcode",
                "Sets the exit code if duration was hit",
                "exitcode") {
            protected void doProcess(String arg, String parameter, LinkedList<String> remainingArgs) {
                configure().setDurationHitExitCode(Integer.parseInt(parameter));
            }
        });
        addOption(new ParameterOption(
                "pl", "propertiesLocation",
                "Sets location(s) to load properties, such as from classpath or file system."
                                            + " You can use comma to separate multiple locations. Camel loads by default from classpath, so use file: as prefix to load from file system.",
                "propertiesLocation") {
            protected void doProcess(String arg, String parameter, LinkedList<String> remainingArgs) {
                setPropertyPlaceholderLocations(parameter);
            }
        });
        addOption(new ParameterOption(
                "cwd", "compileWorkDir",
                "Work directory for compiler. Can be used to write compiled classes or other resources.",
                "compileWorkDir") {
            protected void doProcess(String arg, String parameter, LinkedList<String> remainingArgs) {
                configure().withCompileWorkDir(parameter);
            }
        });
        addOption(new ParameterOption(
                null, "profile",
                "Camel profile to use when running. (dev,test,prod)",
                "profile") {
            protected void doProcess(String arg, String parameter, LinkedList<String> remainingArgs) {
                configure().withProfile(parameter);
            }
        });
    }

    /**
     * Displays the command line options.
     */
    public void showOptions() {
        initOptions();
        showOptionsHeader();

        for (Option option : options) {
            System.out.println(option.getInformation());
        }
    }

    /**
     * Parses the command line arguments.
     */
    public void parseArguments(String[] arguments) {
        LinkedList<String> args = new LinkedList<>(Arrays.asList(arguments));

        boolean valid = true;
        while (!args.isEmpty()) {
            initOptions();
            String arg = args.removeFirst();

            List<Option> matches = findOptions(arg);
            if (matches.size() == 1) {
                matches.get(0).processOption(arg, args);
            } else {
                if (matches.isEmpty()) {
                    System.out.println("Unknown option: " + arg);
                } else {
                    System.out.println("Ambiguous option: " + arg + " ("
                                       + matches.stream().map(Option::getFullName).collect(Collectors.joining(", "))
                                       + ")");
                }
                System.out.println();
                valid = false;
                break;
            }
        }
        if (!valid) {
            showOptions();
            completed();
        }
    }

    /**
     * Finds the options for the argument: the option with the exact name, or else the options whose full name starts
     * with the argument. The argument is ambiguous when more than one option is found.
     */
    private List<Option> findOptions(String arg) {
        for (Option option : options) {
            if (arg.equalsIgnoreCase(option.getAbbreviation()) || arg.equalsIgnoreCase(option.getFullName())) {
                return List.of(option);
            }
        }
        List<Option> answer = new ArrayList<>();
        for (Option option : options) {
            if (option.getFullName().startsWith(arg)) {
                answer.add(option);
            }
        }
        return answer;
    }

    public void addOption(Option option) {
        options.add(option);
    }

    /**
     * Parses the command line arguments then runs the program. The run method will keep blocking until the program is
     * stopped.
     *
     * @return the exit code, usually 0 for normal termination.
     */
    public int run(String[] args) throws Exception {
        parseArguments(args);
        run();

        return getExitCode();
    }

    @Override
    protected void configurePropertiesService(CamelContext camelContext) throws Exception {
        // the profile based properties file is added by the base class, where the profile from SYS or ENV takes
        // precedence over the configured profile
        super.configurePropertiesService(camelContext);

        PropertiesComponent pc = camelContext.getPropertiesComponent();
        if (argumentProperties != null && !argumentProperties.isEmpty()) {
            // register source for command line arguments to be used for property placeholders
            pc.addPropertiesSource(new LoadablePropertiesSource() {
                @Override
                public Properties loadProperties() {
                    return argumentProperties;
                }

                @Override
                public Properties loadProperties(Predicate<String> filter) {
                    Properties answer = new OrderedProperties();

                    for (String name : argumentProperties.stringPropertyNames()) {
                        if (filter.test(name)) {
                            answer.put(name, argumentProperties.get(name));
                        }
                    }

                    return answer;
                }

                @Override
                public void reloadProperties(String location) {
                    // noop
                }

                @Override
                public String getName() {
                    return "CLI";
                }

                @Override
                public String getProperty(String name) {
                    return argumentProperties.getProperty(name);
                }
            });
        }
    }

    /**
     * Displays the header message for the command line options.
     */
    public void showOptionsHeader() {
        System.out.println("Apache Camel Runner takes the following options");
        System.out.println();
    }

    public abstract static class Option {
        private final String abbreviation;
        private final String fullName;
        private final String description;

        /**
         * @param abbreviation the short name, or <tt>null</tt> for an option that has only the full name
         * @param fullName     the full name
         * @param description  the description for the help screen
         */
        public Option(String abbreviation, String fullName, String description) {
            this.abbreviation = abbreviation != null ? "-" + abbreviation : null;
            this.fullName = "-" + fullName;
            this.description = description;
        }

        public boolean processOption(String arg, LinkedList<String> remainingArgs) {
            if (arg.equalsIgnoreCase(abbreviation) || arg.equalsIgnoreCase(fullName) || fullName.startsWith(arg)) {
                doProcess(arg, remainingArgs);
                return true;
            }
            return false;
        }

        public String getAbbreviation() {
            return abbreviation;
        }

        public String getDescription() {
            return description;
        }

        public String getFullName() {
            return fullName;
        }

        protected String getNames() {
            return abbreviation != null ? abbreviation + " or " + fullName : fullName;
        }

        public String getInformation() {
            return "  " + getNames() + " = " + getDescription();
        }

        protected abstract void doProcess(String arg, LinkedList<String> remainingArgs);
    }

    public abstract class ParameterOption extends Option {
        private final String parameterName;

        public ParameterOption(String abbreviation, String fullName, String description, String parameterName) {
            super(abbreviation, fullName, description);
            this.parameterName = parameterName;
        }

        @Override
        protected void doProcess(String arg, LinkedList<String> remainingArgs) {
            if (remainingArgs.isEmpty()) {
                System.err.println("Expected fileName for ");
                showOptions();
                completed();
            } else {
                String parameter = remainingArgs.removeFirst();
                doProcess(arg, parameter, remainingArgs);
            }
        }

        @Override
        public String getInformation() {
            return "  " + getNames() + " <" + parameterName + "> = " + getDescription();
        }

        protected abstract void doProcess(String arg, String parameter, LinkedList<String> remainingArgs);
    }
}
