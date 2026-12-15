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
package org.apache.camel.component.robotframework;

import org.apache.camel.RuntimeCamelException;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;

@UriParams
public class RobotFrameworkCamelConfiguration implements Cloneable {

    @UriParam(description = "The name of the top-level test suite (the robot --name option). By default Robot "
                            + "Framework derives it from the name of the test suite file or directory.")
    private String name;
    @UriParam(description = "The documentation of the top-level test suite (the robot --doc option). If the value is "
                            + "the path of an existing file, Robot Framework reads the documentation from that file.")
    private String document;
    @UriParam(description = "Metadata of the top-level test suite, in the format name:value (the robot --metadata "
                            + "option). Separate several entries with comma.")
    private String metadata;
    @UriParam(description = "Tags that are set to all executed test cases (the robot --settag option). Separate "
                            + "several tags with comma.")
    private String tags;
    @UriParam(description = "Selects the test cases to run by name or long name, such as Parent.Test (the robot "
                            + "--test option). The name is case and space insensitive, and can be a pattern with * "
                            + "and ? wildcards. Separate several names with comma.")
    private String tests;
    @UriParam(description = "Selects the test suites to run by name (the robot --suite option). The name can be a "
                            + "pattern and contain the parent suite name, such as Parent.Suite. Separate several "
                            + "names with comma.")
    private String suites;
    @UriParam(description = "Selects the test cases to run by tag (the robot --include option). A tag can be a "
                            + "pattern, and tags can be combined with AND, OR and NOT, such as fooANDbar. Separate "
                            + "several tags with comma.")
    private String includes;
    @UriParam(description = "Selects the test cases not to run by tag (the robot --exclude option). These test cases "
                            + "are not run even if they match includes. Separate several tags with comma.")
    private String excludes;
    @UriParam(description = "Deprecated since Robot Framework 4.0 (the robot --critical option): a test case that has "
                            + "none of these tags is marked as skipped instead of failed when it fails. Separate "
                            + "several tags with comma.")
    private String criticalTags;
    @UriParam(description = "Deprecated since Robot Framework 4.0 (the robot --noncritical option, an alias of "
                            + "--skiponfailure): a test case that has one of these tags is marked as skipped instead "
                            + "of failed when it fails. Separate several tags with comma.")
    private String nonCriticalTags;
    @Deprecated
    @UriParam(description = "Deprecated: the robot --runmode option was removed in Robot Framework 2.8. "
                            + "Use dryrun, exitOnFailure, skipTeardownOnExit and randomize instead. "
                            + "This option is ignored.")
    private String runMode;
    @UriParam(defaultValue = "false",
              description = "Whether to run in dry run mode (the robot --dryrun option): Robot Framework verifies the "
                            + "test data and runs the test cases without executing the keywords of test libraries. "
                            + "Useful to validate the syntax of the test data.")
    private boolean dryrun;
    @UriParam(defaultValue = "false",
              description = "Whether to skip the teardowns when the test execution is stopped prematurely, such as "
                            + "with exitOnFailure (the robot --skipteardownonexit option).")
    private boolean skipTeardownOnExit;
    @UriParam(defaultValue = "false",
              description = "Whether to stop the test execution as soon as a test case fails (the robot "
                            + "--exitonfailure option). The remaining test cases are marked as failed without "
                            + "running.")
    private boolean exitOnFailure;
    @UriParam(description = "Randomizes the execution order (the robot --randomize option): all (suites and test "
                            + "cases), suites, tests or none. Add :seed to use a given integer random seed, such as "
                            + "tests:1234.")
    private String randomize;
    @UriParam(description = "Variables in the format name:value to pass to Robot Framework (the robot --variable "
                            + "option). Separate several variables with comma. When a variable is also set by the "
                            + "exchange message (body, headers or exchange variables), the message value takes "
                            + "precedence over the endpoint variable on the same name.")
    private String variables;
    @UriParam(description = "Variable files to read variables from (the robot --variablefile option). Arguments to a "
                            + "variable file can be given after its path, separated with colon, such as vars.py:arg1. "
                            + "Separate several files with comma.")
    private String variableFiles;
    @UriParam(description = "The directory where Robot Framework writes the output files (the robot --outputdir "
                            + "option). The relative paths of output, log, report, xunitFile and debugFile are "
                            + "resolved against it. By default the current working directory.")
    private String outputDirectory;
    @UriParam(description = "The path of the XML output file (the robot --output option), relative to outputDirectory "
                            + "unless absolute. Robot Framework uses output.xml by default; NONE disables it, which "
                            + "also disables the log file.")
    private String output;
    @UriParam(description = "The path of the HTML log file (the robot --log option), relative to outputDirectory "
                            + "unless absolute. Robot Framework uses log.html by default; NONE disables it.")
    private String log;
    @UriParam(description = "The path of the HTML report file (the robot --report option), relative to "
                            + "outputDirectory unless absolute. Robot Framework uses report.html by default; NONE "
                            + "disables it.")
    private String report;
    @UriParam(description = "The path of the xUnit compatible XML result file (the robot --xunit option), relative to "
                            + "outputDirectory unless absolute. If not set, the component uses TEST-{resourceUri}.xml "
                            + "(the path of the test suite with its blanks replaced by underscores), so the file is "
                            + "always written.")
    private String xunitFile;
    @UriParam(description = "The path of a debug file that Robot Framework writes during the execution (the robot "
                            + "--debugfile option), relative to outputDirectory unless absolute. Not written unless "
                            + "set.")
    private String debugFile;
    @UriParam(description = "Whether to add a timestamp in the format YYYYMMDD-hhmmss to the names of all output "
                            + "files, between the base name and the extension (the robot --timestampoutputs option).")
    private boolean timestampOutputs;
    @Deprecated
    @UriParam(description = "Deprecated: the robot --splitoutputs option was removed in Robot Framework 3.0. "
                            + "This option is ignored.")
    private String splitOutputs;
    @UriParam(description = "The title of the HTML log file (the robot --logtitle option). By default the suite name "
                            + "followed by Test Log.")
    private String logTitle;
    @UriParam(description = "The title of the HTML report file (the robot --reporttitle option). By default the suite "
                            + "name followed by Test Report.")
    private String reportTitle;
    @Deprecated
    @UriParam(description = "Deprecated: the robot --summarytitle option was removed in Robot Framework 3.0. "
                            + "This option is ignored.")
    private String summaryTitle;
    @UriParam(description = "The background colors of the HTML report file, in the order passed:failed:skipped, where "
                            + "skipped can be omitted (the robot --reportbackground option). Color names and codes "
                            + "both work, such as green:red:yellow.")
    private String reportBackground;
    @UriParam(description = "The threshold level for logging (the robot --loglevel option): TRACE, DEBUG, INFO (the "
                            + "default of Robot Framework), WARN or NONE. Use LEVEL:DEFAULT, such as DEBUG:INFO, to "
                            + "also set the log level that the log file shows by default.")
    private String logLevel;
    @UriParam(description = "How many suite levels to show in the Statistics by Suite table of the log and report "
                            + "files (the robot --suitestatlevel option). By default all levels are shown.")
    private String suiteStatLevel;
    @UriParam(description = "Includes only the matching tags in the Statistics by Tag table of the log and report "
                            + "files (the robot --tagstatinclude option). A tag can be a pattern. Separate several "
                            + "tags with comma.")
    private String tagStatIncludes;
    @UriParam(description = "Excludes the matching tags from the Statistics by Tag table of the log and report files "
                            + "(the robot --tagstatexclude option). A tag can be a pattern. Separate several tags "
                            + "with comma.")
    private String tagStatExcludes;
    @UriParam(description = "Creates combined statistics based on tags, in the format tags:name, which are added to "
                            + "the Statistics by Tag table (the robot --tagstatcombine option). The tags can be "
                            + "combined with AND, OR and NOT, such as tag1ANDtag2:My_name. Separate several entries "
                            + "with comma.")
    private String combinedTagStats;
    @UriParam(description = "Adds documentation to the tags matching a pattern, in the format pattern:doc (the robot "
                            + "--tagdoc option). Separate several entries with comma.")
    private String tagDocs;
    @UriParam(description = "Adds external links to the Statistics by Tag table, in the format pattern:link:title "
                            + "(the robot --tagstatlink option). Separate several entries with comma.")
    private String tagStatLinks;
    @UriParam(description = "Listeners that get notified of the test execution, such as when test cases start and end "
                            + "(the robot --listener option). A listener is a class name or the path of a listener "
                            + "file, and arguments can be given after the name separated with colon, such as "
                            + "MyListener:arg1:arg2. Separate several listeners with comma.")
    private String listeners;
    @UriParam(description = "A single listener that gets notified of the test execution (the robot --listener "
                            + "option), as a class name or the path of a listener file, with arguments after the name "
                            + "separated with colon. Use listeners for several.")
    private String listener;
    @Deprecated
    @UriParam(description = "Deprecated: the robot --warnonskippedfiles option was removed in Robot Framework 3.0. "
                            + "This option is ignored.")
    private boolean warnOnSkippedFiles;
    @Deprecated
    @UriParam(description = "Deprecated: the robot --monitorwidth option was removed in Robot Framework 3.0. "
                            + "This option is ignored.")
    private String monitorWidth;
    @UriParam(description = "ANSI color use in the console output (the robot --consolecolors option): auto (the "
                            + "default, colors on Unix and when output is redirected to a terminal, but not on "
                            + "Windows), on (always on Unix), ansi (like on but with ANSI codes on Windows too), "
                            + "or off (never). It has an effect only when console is not none.")
    private String monitorColors;
    @UriParam(defaultValue = "none",
              enums = "verbose,dotted,quiet,none",
              description = "How Robot Framework writes to the console (the robot --console option): verbose, dotted, "
                            + "quiet, or none. The default is none: the component only uses the return code and the "
                            + "output files, and Robot Framework runs in the JVM of the application, where its console "
                            + "stream is shared and stays unusable for the later runs once a run is interrupted, for "
                            + "example when a route is stopped during a run.")
    private String console = "none";
    @UriParam(description = "The path of a text file to read more robot command line arguments from, one per line "
                            + "(the robot --argumentfile option).")
    private String argumentFiles;
    @UriParam(description = "Whether to run the test suite even if it has no test cases, for example when includes or "
                            + "excludes match none (the robot --runemptysuite option). Otherwise an empty test suite "
                            + "is an error.")
    private boolean runEmptySuite;
    @UriParam(description = "The path of the XML output file of an earlier run, to run again only the test cases that "
                            + "failed in it (the robot --rerunfailed option).")
    private String runFailed;
    @UriParam(description = "Whether the return code in the CamelRobotReturnCode header is 0 even if test cases fail "
                            + "(the robot --nostatusrc option). Error codes, such as for invalid test data, are "
                            + "returned as usual.")
    private boolean noStatusReturnCode;
    @UriParam(description = "Whether the CamelRobotResourceUri header can set the test suite file or directory to run "
                            + "instead of the resourceUri of the endpoint. Enabling this lets a message choose which "
                            + "tests run, which is a security risk if the header comes from an untrusted sender, so "
                            + "use this with care.")
    private boolean allowTemplateFromHeader;
    @UriParam(description = "Whether to also pass the exchange properties to the test, as properties.name variables. "
                            + "By default only the message body, headers and exchange variables are passed.")
    private boolean allowContextMapAll;

    public String getName() {
        return name;
    }

    public String getDocument() {
        return document;
    }

    public String getMetadata() {
        return metadata;
    }

    public String getTags() {
        return tags;
    }

    public String getTests() {
        return tests;
    }

    public String getSuites() {
        return suites;
    }

    public String getIncludes() {
        return includes;
    }

    public String getExcludes() {
        return excludes;
    }

    public String getCriticalTags() {
        return criticalTags;
    }

    public String getNonCriticalTags() {
        return nonCriticalTags;
    }

    @Deprecated
    public String getRunMode() {
        return runMode;
    }

    public boolean isDryrun() {
        return dryrun;
    }

    public boolean isSkipTeardownOnExit() {
        return skipTeardownOnExit;
    }

    public boolean isExitOnFailure() {
        return exitOnFailure;
    }

    public String getRandomize() {
        return randomize;
    }

    public String getVariables() {
        return variables;
    }

    public String getVariableFiles() {
        return variableFiles;
    }

    public String getOutputDirectory() {
        return outputDirectory;
    }

    public String getOutput() {
        return output;
    }

    public String getLog() {
        return log;
    }

    public String getReport() {
        return report;
    }

    public String getXunitFile() {
        return xunitFile;
    }

    public String getDebugFile() {
        return debugFile;
    }

    public boolean isTimestampOutputs() {
        return timestampOutputs;
    }

    @Deprecated
    public String getSplitOutputs() {
        return splitOutputs;
    }

    public String getLogTitle() {
        return logTitle;
    }

    public String getReportTitle() {
        return reportTitle;
    }

    @Deprecated
    public String getSummaryTitle() {
        return summaryTitle;
    }

    public String getReportBackground() {
        return reportBackground;
    }

    public String getLogLevel() {
        return logLevel;
    }

    public String getSuiteStatLevel() {
        return suiteStatLevel;
    }

    public String getTagStatIncludes() {
        return tagStatIncludes;
    }

    public String getTagStatExcludes() {
        return tagStatExcludes;
    }

    public String getCombinedTagStats() {
        return combinedTagStats;
    }

    public String getTagDocs() {
        return tagDocs;
    }

    public String getTagStatLinks() {
        return tagStatLinks;
    }

    public String getListeners() {
        return listeners;
    }

    public String getListener() {
        return listener;
    }

    @Deprecated
    public boolean isWarnOnSkippedFiles() {
        return warnOnSkippedFiles;
    }

    @Deprecated
    public String getMonitorWidth() {
        return monitorWidth;
    }

    public String getConsole() {
        return console;
    }

    /**
     * How Robot Framework writes to the console (the robot --console option): verbose, dotted, quiet, or none. The
     * default is none: the component only uses the return code and the output files, and Robot Framework runs in the
     * JVM of the application, where its console stream is shared and stays unusable for the later runs once a run is
     * interrupted, for example when a route is stopped during a run.
     */
    public void setConsole(String console) {
        this.console = console;
    }

    public String getMonitorColors() {
        return monitorColors;
    }

    public String getArgumentFiles() {
        return argumentFiles;
    }

    public boolean isRunEmptySuite() {
        return runEmptySuite;
    }

    public String getRunFailed() {
        return runFailed;
    }

    public boolean isNoStatusReturnCode() {
        return noStatusReturnCode;
    }

    /**
     * The name of the top-level test suite (the robot --name option). By default Robot Framework derives it from the
     * name of the test suite file or directory.
     */
    public void setName(String name) {
        this.name = name;
    }

    /**
     * The documentation of the top-level test suite (the robot --doc option). If the value is the path of an existing
     * file, Robot Framework reads the documentation from that file.
     */
    public void setDocument(String document) {
        this.document = document;
    }

    /**
     * Metadata of the top-level test suite, in the format name:value (the robot --metadata option). Separate several
     * entries with comma.
     */
    public void setMetadata(String metadata) {
        this.metadata = metadata;
    }

    /**
     * Tags that are set to all executed test cases (the robot --settag option). Separate several tags with comma.
     */
    public void setTags(String tags) {
        this.tags = tags;
    }

    /**
     * Selects the test cases to run by name or long name, such as Parent.Test (the robot --test option). The name is
     * case and space insensitive, and can be a pattern with * and ? wildcards. Separate several names with comma.
     */
    public void setTests(String tests) {
        this.tests = tests;
    }

    /**
     * Selects the test suites to run by name (the robot --suite option). The name can be a pattern and contain the
     * parent suite name, such as Parent.Suite. Separate several names with comma.
     */
    public void setSuites(String suites) {
        this.suites = suites;
    }

    /**
     * Selects the test cases to run by tag (the robot --include option). A tag can be a pattern, and tags can be
     * combined with AND, OR and NOT, such as fooANDbar. Separate several tags with comma.
     */
    public void setIncludes(String includes) {
        this.includes = includes;
    }

    /**
     * Selects the test cases not to run by tag (the robot --exclude option). These test cases are not run even if they
     * match includes. Separate several tags with comma.
     */
    public void setExcludes(String excludes) {
        this.excludes = excludes;
    }

    /**
     * Deprecated since Robot Framework 4.0 (the robot --critical option): a test case that has none of these tags is
     * marked as skipped instead of failed when it fails. Separate several tags with comma.
     */
    public void setCriticalTags(String criticalTags) {
        this.criticalTags = criticalTags;
    }

    /**
     * Deprecated since Robot Framework 4.0 (the robot --noncritical option, an alias of --skiponfailure): a test case
     * that has one of these tags is marked as skipped instead of failed when it fails. Separate several tags with
     * comma.
     */
    public void setNonCriticalTags(String nonCriticalTags) {
        this.nonCriticalTags = nonCriticalTags;
    }

    /**
     * Deprecated: the robot --runmode option was removed in Robot Framework 2.8. Use dryrun, exitOnFailure,
     * skipTeardownOnExit and randomize instead. This option is ignored.
     */
    @Deprecated
    public void setRunMode(String runMode) {
        this.runMode = runMode;
    }

    /**
     * Whether to run in dry run mode (the robot --dryrun option): Robot Framework verifies the test data and runs the
     * test cases without executing the keywords of test libraries. Useful to validate the syntax of the test data.
     */
    public void setDryrun(boolean dryrun) {
        this.dryrun = dryrun;
    }

    /**
     * Whether to skip the teardowns when the test execution is stopped prematurely, such as with exitOnFailure (the
     * robot --skipteardownonexit option).
     */
    public void setSkipTeardownOnExit(boolean skipTeardownOnExit) {
        this.skipTeardownOnExit = skipTeardownOnExit;
    }

    /**
     * Whether to stop the test execution as soon as a test case fails (the robot --exitonfailure option). The remaining
     * test cases are marked as failed without running.
     */
    public void setExitOnFailure(boolean exitOnFailure) {
        this.exitOnFailure = exitOnFailure;
    }

    /**
     * Randomizes the execution order (the robot --randomize option): all (suites and test cases), suites, tests or
     * none. Add :seed to use a given integer random seed, such as tests:1234.
     */
    public void setRandomize(String randomize) {
        this.randomize = randomize;
    }

    /**
     * Variables in the format name:value to pass to Robot Framework (the robot --variable option). Separate several
     * variables with comma. When a variable is also set by the exchange message (body, headers or exchange variables),
     * the message value takes precedence over the endpoint variable on the same name.
     */
    public void setVariables(String variables) {
        this.variables = variables;
    }

    /**
     * Variable files to read variables from (the robot --variablefile option). Arguments to a variable file can be
     * given after its path, separated with colon, such as vars.py:arg1. Separate several files with comma.
     */
    public void setVariableFiles(String variableFiles) {
        this.variableFiles = variableFiles;
    }

    /**
     * The directory where Robot Framework writes the output files (the robot --outputdir option). The relative paths of
     * output, log, report, xunitFile and debugFile are resolved against it. By default the current working directory.
     */
    public void setOutputDirectory(String outputDirectory) {
        this.outputDirectory = outputDirectory;
    }

    /**
     * The path of the XML output file (the robot --output option), relative to outputDirectory unless absolute. Robot
     * Framework uses output.xml by default; NONE disables it, which also disables the log file.
     */
    public void setOutput(String output) {
        this.output = output;
    }

    /**
     * The path of the HTML log file (the robot --log option), relative to outputDirectory unless absolute. Robot
     * Framework uses log.html by default; NONE disables it.
     */
    public void setLog(String log) {
        this.log = log;
    }

    /**
     * The path of the HTML report file (the robot --report option), relative to outputDirectory unless absolute. Robot
     * Framework uses report.html by default; NONE disables it.
     */
    public void setReport(String report) {
        this.report = report;
    }

    /**
     * The path of the xUnit compatible XML result file (the robot --xunit option), relative to outputDirectory unless
     * absolute. If not set, the component uses TEST-{resourceUri}.xml (the path of the test suite with its blanks
     * replaced by underscores), so the file is always written.
     */
    public void setXunitFile(String xunitFile) {
        this.xunitFile = xunitFile;
    }

    /**
     * The path of a debug file that Robot Framework writes during the execution (the robot --debugfile option),
     * relative to outputDirectory unless absolute. Not written unless set.
     */
    public void setDebugFile(String debugString) {
        this.debugFile = debugString;
    }

    /**
     * Whether to add a timestamp in the format YYYYMMDD-hhmmss to the names of all output files, between the base name
     * and the extension (the robot --timestampoutputs option).
     */
    public void setTimestampOutputs(boolean timestampOutputs) {
        this.timestampOutputs = timestampOutputs;
    }

    /**
     * Deprecated: the robot --splitoutputs option was removed in Robot Framework 3.0. This option is ignored.
     */
    @Deprecated
    public void setSplitOutputs(String splitOutputs) {
        this.splitOutputs = splitOutputs;
    }

    /**
     * The title of the HTML log file (the robot --logtitle option). By default the suite name followed by Test Log.
     */
    public void setLogTitle(String logTitle) {
        this.logTitle = logTitle;
    }

    /**
     * The title of the HTML report file (the robot --reporttitle option). By default the suite name followed by Test
     * Report.
     */
    public void setReportTitle(String reportTitle) {
        this.reportTitle = reportTitle;
    }

    /**
     * Deprecated: the robot --summarytitle option was removed in Robot Framework 3.0. This option is ignored.
     */
    @Deprecated
    public void setSummaryTitle(String summaryTitle) {
        this.summaryTitle = summaryTitle;
    }

    /**
     * The background colors of the HTML report file, in the order passed:failed:skipped, where skipped can be omitted
     * (the robot --reportbackground option). Color names and codes both work, such as green:red:yellow.
     */
    public void setReportBackground(String reportBackground) {
        this.reportBackground = reportBackground;
    }

    /**
     * The threshold level for logging (the robot --loglevel option): TRACE, DEBUG, INFO (the default of Robot
     * Framework), WARN or NONE. Use LEVEL:DEFAULT, such as DEBUG:INFO, to also set the log level that the log file
     * shows by default.
     */
    public void setLogLevel(String logLevel) {
        this.logLevel = logLevel;
    }

    /**
     * How many suite levels to show in the Statistics by Suite table of the log and report files (the robot
     * --suitestatlevel option). By default all levels are shown.
     */
    public void setSuiteStatLevel(String suiteStatLevel) {
        this.suiteStatLevel = suiteStatLevel;
    }

    /**
     * Includes only the matching tags in the Statistics by Tag table of the log and report files (the robot
     * --tagstatinclude option). A tag can be a pattern. Separate several tags with comma.
     */
    public void setTagStatIncludes(String tagStatIncludes) {
        this.tagStatIncludes = tagStatIncludes;
    }

    /**
     * Excludes the matching tags from the Statistics by Tag table of the log and report files (the robot
     * --tagstatexclude option). A tag can be a pattern. Separate several tags with comma.
     */
    public void setTagStatExcludes(String tagStatExcludes) {
        this.tagStatExcludes = tagStatExcludes;
    }

    /**
     * Creates combined statistics based on tags, in the format tags:name, which are added to the Statistics by Tag
     * table (the robot --tagstatcombine option). The tags can be combined with AND, OR and NOT, such as
     * tag1ANDtag2:My_name. Separate several entries with comma.
     */
    public void setCombinedTagStats(String combinedTagStats) {
        this.combinedTagStats = combinedTagStats;
    }

    /**
     * Adds documentation to the tags matching a pattern, in the format pattern:doc (the robot --tagdoc option).
     * Separate several entries with comma.
     */
    public void setTagDocs(String tagDocs) {
        this.tagDocs = tagDocs;
    }

    /**
     * Adds external links to the Statistics by Tag table, in the format pattern:link:title (the robot --tagstatlink
     * option). Separate several entries with comma.
     */
    public void setTagStatLinks(String tagStatLinks) {
        this.tagStatLinks = tagStatLinks;
    }

    /**
     * Listeners that get notified of the test execution, such as when test cases start and end (the robot --listener
     * option). A listener is a class name or the path of a listener file, and arguments can be given after the name
     * separated with colon, such as MyListener:arg1:arg2. Separate several listeners with comma.
     */
    public void setListeners(String listeners) {
        this.listeners = listeners;
    }

    /**
     * A single listener that gets notified of the test execution (the robot --listener option), as a class name or the
     * path of a listener file, with arguments after the name separated with colon. Use listeners for several.
     */
    public void setListener(String listener) {
        this.listener = listener;
    }

    /**
     * Deprecated: the robot --warnonskippedfiles option was removed in Robot Framework 3.0. This option is ignored.
     */
    @Deprecated
    public void setWarnOnSkippedFiles(boolean warnOnSkippedFiles) {
        this.warnOnSkippedFiles = warnOnSkippedFiles;
    }

    /**
     * Deprecated: the robot --monitorwidth option was removed in Robot Framework 3.0. This option is ignored.
     */
    @Deprecated
    public void setMonitorWidth(String monitorWidth) {
        this.monitorWidth = monitorWidth;
    }

    /**
     * ANSI color use in the console output (the robot --consolecolors option): auto (the default, colors on Unix and
     * when output is redirected to a terminal, but not on Windows), on (always on Unix), ansi (like on but with ANSI
     * codes on Windows too), or off (never). It has an effect only when console is not none.
     */
    public void setMonitorColors(String monitorColors) {
        this.monitorColors = monitorColors;
    }

    /**
     * The path of a text file to read more robot command line arguments from, one per line (the robot --argumentfile
     * option).
     */
    public void setArgumentFiles(String argumentFiles) {
        this.argumentFiles = argumentFiles;
    }

    /**
     * Whether to run the test suite even if it has no test cases, for example when includes or excludes match none (the
     * robot --runemptysuite option). Otherwise an empty test suite is an error.
     */
    public void setRunEmptySuite(boolean runEmptySuite) {
        this.runEmptySuite = runEmptySuite;
    }

    /**
     * The path of the XML output file of an earlier run, to run again only the test cases that failed in it (the robot
     * --rerunfailed option).
     */
    public void setRunFailed(String runFailed) {
        this.runFailed = runFailed;
    }

    /**
     * Whether the return code in the CamelRobotReturnCode header is 0 even if test cases fail (the robot --nostatusrc
     * option). Error codes, such as for invalid test data, are returned as usual.
     */
    public void setNoStatusReturnCode(boolean noStatusReturnCode) {
        this.noStatusReturnCode = noStatusReturnCode;
    }

    public boolean isAllowTemplateFromHeader() {
        return allowTemplateFromHeader;
    }

    /**
     * Whether the CamelRobotResourceUri header can set the test suite file or directory to run instead of the
     * resourceUri of the endpoint. Enabling this lets a message choose which tests run, which is a security risk if the
     * header comes from an untrusted sender, so use this with care.
     */
    public void setAllowTemplateFromHeader(boolean allowTemplateFromHeader) {
        this.allowTemplateFromHeader = allowTemplateFromHeader;
    }

    public boolean isAllowContextMapAll() {
        return allowContextMapAll;
    }

    /**
     * Whether to also pass the exchange properties to the test, as properties.name variables. By default only the
     * message body, headers and exchange variables are passed.
     */
    public void setAllowContextMapAll(boolean allowContextMapAll) {
        this.allowContextMapAll = allowContextMapAll;
    }

    public RobotFrameworkCamelConfiguration copy() {
        try {
            return (RobotFrameworkCamelConfiguration) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }

}
