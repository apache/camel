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
package org.apache.camel.maven.packaging;

import java.util.ArrayList;
import java.util.List;

import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugin.logging.SystemStreamLog;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OptionDocsReportTest {

    private final OptionDocsReport report = new OptionDocsReport();
    private final List<String> infos = new ArrayList<>();
    private final List<String> warnings = new ArrayList<>();
    private final SystemStreamLog log = new SystemStreamLog() {
        @Override
        public void info(CharSequence content) {
            infos.add(content.toString());
        }

        @Override
        public void warn(CharSequence content) {
            warnings.add(content.toString());
        }
    };

    @Test
    void sameTextIsNotReported() {
        report.both("org.foo.FooEndpoint", "name", "The name of the foo.",
                "The name of the\n foo");
        report.both("org.foo.FooEndpoint", "size", "The size of the foo.", "The <b>size</b> of the foo.");

        assertThat(report.isEmpty()).isTrue();
    }

    @Test
    void javadocMarkupIsNotADifference() {
        report.both("org.foo.FooDefinition", "controller", "To use an AggregateController to control the foo.",
                "To use an {@link org.foo.AggregateController} to control the {@code foo}.\n\n@param  controller the controller\n@return the builder");
        report.both("org.foo.FooDefinition", "timeout", "The timeout of the foo.",
                "The {@link #timeout(long) timeout} of the foo.");

        assertThat(report.isEmpty()).isTrue();
        assertThat(OptionDocsReport.normalize("Uses {@link org.foo.Bar#baz} and {@code null}.\n@since 4.25"))
                .isEqualTo("Uses Bar#baz and null");
    }

    @Test
    void characterEntitiesAreNotADifference() {
        // the Javadoc that the build writes escapes the text of the annotation
        report.both("org.foo.FooEndpoint", "password", "Special characters (such as ?, /, @, &) and <b>.",
                "Special characters (such as ?, /, &#64;, &amp;) and &lt;b&gt;.");

        // an escaped @ at the start of a line is no block tag
        report.both("org.foo.FooEndpoint", "compensate", "The methods annotated with @CompensateFor run.",
                "The methods annotated with\n&#64;CompensateFor run.");

        assertThat(report.differentCount()).isZero();
    }

    @Test
    void codeSpanIsNotADifference() {
        // the Javadoc that the build writes has the code span of the annotation as {@code}
        report.both("org.foo.FooEndpoint", "fileName", "The header `CamelFileName` has the name.",
                "The header {@code CamelFileName} has the name.");

        assertThat(report.differentCount()).isZero();

        report.both("org.foo.FooEndpoint", "fileName", "The header `CamelFileName` has the name.",
                "The header {@code CamelFilePath} has the name.");

        assertThat(report.differentCount()).isEqualTo(1);
    }

    @Test
    void annotationWithoutJavadocIsNotReported() {
        report.both("org.foo.FooEndpoint", "name", "The name of the foo.", null);
        report.both("org.foo.FooEndpoint", "size", "The size of the foo.", "");

        assertThat(report.isEmpty()).isTrue();
    }

    @Test
    void differentTextIsReported() throws MojoFailureException {
        report.both("org.foo.FooEndpoint", "name", "The name.", "The name of the foo, which must be unique.");

        assertThat(report.differentCount()).isEqualTo(1);
        assertThat(report.javadocOnlyCount()).isZero();

        // a difference is no failure, also in strict mode
        report.complete(log, true, true);
        assertThat(warnings).singleElement().asString()
                .contains("org.foo.FooEndpoint: name")
                .contains("annotation: The name\n")
                .endsWith("javadoc:    The name of the foo, which must be unique");
    }

    @Test
    void javadocOnlyIsSummarized() throws MojoFailureException {
        report.javadocOnly("org.foo.FooEndpoint", "name", "org.foo.FooEndpoint#setName");
        report.javadocOnly("org.foo.FooEndpoint", "size", "org.foo.FooEndpoint#size");
        // the same option seen again, for example for another scheme of the component
        report.javadocOnly("org.foo.FooEndpoint", "size", "org.foo.FooEndpoint#size");

        report.complete(log, false, false);

        assertThat(warnings).isEmpty();
        assertThat(infos).singleElement().asString()
                .startsWith("2 options take their description from Javadoc")
                .contains("-D" + OptionDocsReport.REPORT_PROPERTY + "=true");
    }

    @Test
    void javadocOnlyIsListed() throws MojoFailureException {
        report.javadocOnly("org.foo.FooEndpoint", "name", "org.foo.FooEndpoint#setName");

        report.complete(log, false, true);

        assertThat(infos).isEmpty();
        assertThat(warnings).containsExactly(
                "Option description only in Javadoc: org.foo.FooEndpoint: name (org.foo.FooEndpoint#setName)");
    }

    @Test
    void javadocOnlyFailsWhenStrict() {
        report.javadocOnly("org.foo.FooEndpoint", "name", "org.foo.FooEndpoint#setName");

        assertThatThrownBy(() -> report.complete(log, true, false))
                .isInstanceOf(MojoFailureException.class)
                .hasMessageContaining("1 option takes its description from Javadoc")
                .hasMessageContaining(OptionDocsReport.STRICT_PROPERTY + "=true")
                .hasMessageContaining("org.foo.FooEndpoint: name (org.foo.FooEndpoint#setName)");
    }

    @Test
    void fieldJavadocIsSummarized() throws MojoFailureException {
        report.fieldJavadoc("org.foo.FooConfiguration", "size");
        // the same field seen again, for example for another endpoint of the component
        report.fieldJavadoc("org.foo.FooConfiguration", "size");

        report.complete(log, false, false);

        assertThat(report.fieldJavadocCount()).isEqualTo(1);
        assertThat(infos).singleElement().asString()
                .startsWith("1 field with @UriParam or @UriPath has Javadoc")
                .contains("-D" + OptionDocsReport.REPORT_PROPERTY + "=true");
    }

    @Test
    void fieldJavadocIsListed() throws MojoFailureException {
        report.fieldJavadoc("org.foo.FooConfiguration", "size");

        report.complete(log, false, true);

        assertThat(warnings).containsExactly(
                "Option field has Javadoc, a second copy of the description of its annotation: org.foo.FooConfiguration#size");
    }

    @Test
    void fieldJavadocFailsWhenStrict() {
        report.javadocOnly("org.foo.FooEndpoint", "name", "org.foo.FooEndpoint#setName");
        report.fieldJavadoc("org.foo.FooConfiguration", "size");

        assertThatThrownBy(() -> report.complete(log, true, false))
                .isInstanceOf(MojoFailureException.class)
                .hasMessageContaining("1 option takes its description from Javadoc")
                .hasMessageContaining("1 field with @UriParam or @UriPath has Javadoc")
                .hasMessageContaining("    org.foo.FooConfiguration#size");
    }

    @Test
    void nothingToReport() {
        assertThatCode(() -> report.complete(log, true, true)).doesNotThrowAnyException();
        assertThat(infos).isEmpty();
        assertThat(warnings).isEmpty();
    }
}
