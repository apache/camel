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
package org.apache.camel.component.jdbc;

import java.util.ArrayList;
import java.util.List;

import org.apache.camel.CamelContext;
import org.apache.camel.EndpointInject;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.spi.Registry;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

/**
 * With {@code outputClass}, the value of each column is set on the bean as the JDBC driver returns it, converted to the
 * type of the property, with every outputType. A text with a property placeholder, or a text that starts with #, is set
 * as it is, also when the property or the bean it names exists.
 */
public class JdbcProducerOutputClassValueAsGivenTest extends AbstractJdbcTestSupport {

    private static final String QUERY = "select * from note order by id";

    // the content of the rows of the note table, in the order of their id
    private static final List<String> CONTENTS
            = List.of("Template {{name}}", "#bean:team", "#team", "#1 Team", "Plain text");

    @EndpointInject("mock:row")
    private MockEndpoint row;

    @Override
    public void setupResources() {
        super.setupResources();
        JdbcTemplate jdbc = new JdbcTemplate(db);
        jdbc.execute("create table note (id integer, content varchar(40))");
        for (int i = 0; i < CONTENTS.size(); i++) {
            jdbc.update("insert into note values (?, ?)", i + 1, CONTENTS.get(i));
        }
    }

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext camelContext = super.createCamelContext();
        camelContext.getPropertiesComponent().addInitialProperty("name", "Camel");
        return camelContext;
    }

    @Override
    protected void bindToRegistry(Registry registry) {
        registry.bind("team", "Riders");
    }

    @Test
    public void columnValueIsSetAsGivenForSelectList() {
        List<?> notes = template.requestBody("direct:selectList", QUERY, List.class);

        assertEquals(CONTENTS, contentsOf(notes));
    }

    @Test
    public void columnValueIsSetAsGivenForSelectOne() {
        List<Object> notes = new ArrayList<>();
        for (int id = 1; id <= CONTENTS.size(); id++) {
            notes.add(template.requestBody("direct:selectOne", "select * from note where id = " + id));
        }

        assertEquals(CONTENTS, contentsOf(notes));
    }

    @Test
    public void columnValueIsSetAsGivenForStreamList() throws Exception {
        row.expectedMessageCount(CONTENTS.size());

        template.sendBody("direct:streamList", QUERY);

        MockEndpoint.assertIsSatisfied(context);
        assertEquals(CONTENTS, contentsOf(row.getReceivedExchanges().stream().map(e -> e.getMessage().getBody()).toList()));
    }

    // the content of each note, which must be the Note of the row with the id of its position
    private static List<String> contentsOf(List<?> notes) {
        List<String> contents = new ArrayList<>();
        for (int i = 0; i < notes.size(); i++) {
            Note note = assertInstanceOf(Note.class, notes.get(i));
            assertEquals(i + 1, note.getId());
            contents.add(note.getContent());
        }
        return contents;
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:selectList")
                        .to("jdbc:testdb?outputType=SelectList&outputClass=" + Note.class.getName());
                from("direct:selectOne")
                        .to("jdbc:testdb?outputType=SelectOne&outputClass=" + Note.class.getName());
                from("direct:streamList")
                        .to("jdbc:testdb?outputType=StreamList&outputClass=" + Note.class.getName())
                        .split(body()).streaming()
                            .to("mock:row")
                        .end();
            }
        };
    }

    public static class Note {

        private int id;
        private String content;

        public int getId() {
            return id;
        }

        public void setId(int id) {
            this.id = id;
        }

        public String getContent() {
            return content;
        }

        public void setContent(String content) {
            this.content = content;
        }
    }
}
