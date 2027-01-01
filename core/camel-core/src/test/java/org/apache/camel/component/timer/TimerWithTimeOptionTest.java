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
package org.apache.camel.component.timer;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.Date;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.Exchange;
import org.apache.camel.FailedToCreateRouteException;
import org.apache.camel.ResolveEndpointFailedException;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class TimerWithTimeOptionTest extends ContextTestSupport {

    @Override
    public boolean isUseRouteBuilder() {
        return false;
    }

    @Test
    public void testFiredInFutureWithTPattern() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                Date future = new Date(new Date().getTime() + 10);

                SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS");
                String time = sdf.format(future);

                fromF("timer://foo?delay=0&period=10&time=%s", time).to("mock:result");
            }
        });

        MockEndpoint mock = getMockEndpoint("mock:result");
        // period is 10 so we can get more messages
        mock.expectedMinimumMessageCount(1);

        context.start();

        assertMockEndpointsSatisfied();
    }

    @Test
    public void testFiredInFutureWithTPatternNoPeriod() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                Date future = new Date(new Date().getTime() + 10);

                SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS");
                String time = sdf.format(future);

                fromF("timer://foo?period=0&time=%s", time).to("mock:result");
            }
        });

        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(1);

        context.start();

        assertMockEndpointsSatisfied();
    }

    @Test
    public void testFiredInFutureWithTPatternFixedRate() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                Date future = new Date(new Date().getTime() + 10);

                SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS");
                String time = sdf.format(future);

                fromF("timer://foo?delay=0&period=10&fixedRate=true&time=%s", time).to("mock:result");
            }
        });

        MockEndpoint mock = getMockEndpoint("mock:result");
        // period is 10 so we can get more messages
        mock.expectedMinimumMessageCount(1);

        context.start();

        assertMockEndpointsSatisfied();
    }

    @Test
    public void testFiredInFutureWithTPatternFixedRateNoPeriod() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                Date future = new Date(new Date().getTime() + 10);

                SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS");
                String time = sdf.format(future);

                fromF("timer://foo?period=0&fixedRate=true&time=%s", time).to("mock:result");
            }
        });

        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(1);
        mock.setAssertPeriod(200);

        context.start();

        assertMockEndpointsSatisfied();
    }

    @Test
    public void testFiredInFutureWithoutTPattern() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                Date future = new Date(new Date().getTime() + 10);

                SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS");
                String time = sdf.format(future);

                fromF("timer://foo?delay=0&period=10&time=%s", time).to("mock:result");
            }
        });

        MockEndpoint mock = getMockEndpoint("mock:result");
        // period is 10 so we can get more messages
        mock.expectedMinimumMessageCount(1);

        context.start();

        assertMockEndpointsSatisfied();
    }

    @Test
    public void testFiredInFutureWithoutTPatternNoPeriod() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                Date future = new Date(new Date().getTime() + 10);

                SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS");
                String time = sdf.format(future);

                fromF("timer://foo?delay=0&period=0&time=%s", time).to("mock:result");
            }
        });

        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(1);

        context.start();

        assertMockEndpointsSatisfied();
    }

    @Test
    public void testFiredInFutureCustomPattern() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                Date future = new Date(new Date().getTime() + 10);

                SimpleDateFormat sdf = new SimpleDateFormat("dd-MM-yyyy HH:mm:ss.SSS");
                String time = sdf.format(future);

                fromF("timer://foo?delay=0&period=10&time=%s&pattern=dd-MM-yyyy HH:mm:ss.SSS", time).to("mock:result");
            }
        });

        MockEndpoint mock = getMockEndpoint("mock:result");
        // period is 10 so we can get more messages
        mock.expectedMinimumMessageCount(1);

        context.start();

        assertMockEndpointsSatisfied();
    }

    @Test
    public void testFiredInFutureCustomPatternNoPeriod() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                Date future = new Date(new Date().getTime() + 10);

                SimpleDateFormat sdf = new SimpleDateFormat("dd-MM-yyyy HH:mm:ss.SSS");
                String time = sdf.format(future);

                fromF("timer://foo?delay=0&period=0&time=%s&pattern=dd-MM-yyyy HH:mm:ss.SSS", time).to("mock:result");
            }
        });

        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(1);

        context.start();

        assertMockEndpointsSatisfied();
    }

    @Test
    public void testFiredInFutureIllegalTime() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                fromF("timer://foo?time=%s", "20090101").to("mock:result");
            }
        });

        assertThrows(FailedToCreateRouteException.class, () -> context.start(), "Should throw an exception");
    }

    @Test
    public void testIllegalTimeNamesValueAndPattern() {
        ResolveEndpointFailedException e = assertThrows(ResolveEndpointFailedException.class,
                () -> context.getEndpoint("timer://foo?time=20090101"));

        IllegalArgumentException cause = assertInstanceOf(IllegalArgumentException.class, e.getCause());
        assertTrue(cause.getMessage().contains("20090101"), cause.getMessage());
        assertTrue(cause.getMessage().contains("yyyy-MM-dd HH:mm:ss"), cause.getMessage());
        assertInstanceOf(ParseException.class, cause.getCause());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '"', value = {
            "23:30:00             | HH:mm:ss",
            // the letters in quotes are text and not a year
            "day 23:30            | 'day' HH:mm",
            "12 o'clock day       | hh 'o''clock day'",
            // a month and a day without a year is a date in 1970
            "12-24 23:30          | MM-dd HH:mm" })
    public void testTimeWithoutYear(String time, String pattern) {
        ResolveEndpointFailedException e = assertThrows(ResolveEndpointFailedException.class,
                () -> context.getEndpoint("timer://foo?time=" + time + "&pattern=" + pattern));

        IllegalArgumentException cause = assertInstanceOf(IllegalArgumentException.class, e.getCause());
        assertTrue(cause.getMessage().contains(time), cause.getMessage());
        assertTrue(cause.getMessage().contains(pattern), cause.getMessage());
        assertTrue(cause.getMessage().contains("cron"), cause.getMessage());
    }

    @ParameterizedTest
    @ValueSource(strings = { "yyyy-MM-dd'T'HH:mm", "dd/MM/yy HH:mm", "YYYY-'W'ww-u HH:mm" })
    public void testTimeWithYear(String pattern) throws Exception {
        SimpleDateFormat sdf = new SimpleDateFormat(pattern);
        String time = sdf.format(new Date());

        TimerEndpoint endpoint
                = context.getEndpoint("timer://foo?time=" + time + "&pattern=" + pattern, TimerEndpoint.class);

        assertEquals(sdf.parse(time), endpoint.getTime());
    }

    @Test
    public void testPastTimeFixedRateDoesNotCatchUp() throws Exception {
        String time = "2020-01-01T00:00:00";

        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                // one hour, so only the first fire is in the time of this test
                fromF("timer://foo?period=3600000&fixedRate=true&includeMetadata=true&time=%s", time).to("mock:result");
            }
        });

        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(1);
        mock.setAssertPeriod(200);
        // the configured time and not the time of the first fire
        mock.expectedPropertyReceived(Exchange.TIMER_TIME, new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss").parse(time));

        context.start();

        assertMockEndpointsSatisfied();
    }

}
