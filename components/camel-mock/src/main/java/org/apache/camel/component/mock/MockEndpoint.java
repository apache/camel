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
package org.apache.camel.component.mock;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

import org.apache.camel.AfterPropertiesConfigured;
import org.apache.camel.AsyncCallback;
import org.apache.camel.CamelContext;
import org.apache.camel.Category;
import org.apache.camel.Component;
import org.apache.camel.Consumer;
import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePattern;
import org.apache.camel.Expression;
import org.apache.camel.Handler;
import org.apache.camel.Message;
import org.apache.camel.Predicate;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.BrowsableEndpoint;
import org.apache.camel.spi.CamelLogger;
import org.apache.camel.spi.HeadersMapFactory;
import org.apache.camel.spi.InterceptSendToEndpoint;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.NotifyBuilderMatcher;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.CamelContextHelper;
import org.apache.camel.support.DefaultAsyncProducer;
import org.apache.camel.support.DefaultEndpoint;
import org.apache.camel.support.ExchangeHelper;
import org.apache.camel.support.ExpressionComparator;
import org.apache.camel.support.processor.ThroughputLogger;
import org.apache.camel.util.FileUtil;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.StopWatch;
import org.apache.camel.util.URISupport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Test routes by recording the messages sent to the endpoint and checking them against expectations.
 * <p/>
 * A Mock endpoint which provides a literate, fluent API for testing routes using a <a href="http://jmock.org/">JMock
 * style</a> API.
 * <p/>
 * The mock endpoint have two sets of methods
 * <ul>
 * <li>expectedXXX or expectsXXX - To set pre conditions, before the test is executed</li>
 * <li>assertXXX - To assert assertions, after the test has been executed</li>
 * </ul>
 * Its <b>important</b> to know the difference between the two sets. The former is used to set expectations before the
 * test is being started (e.g., before the mock receives messages). The latter is used after the test has been executed,
 * to verify the expectations; or other assertions which you can perform after the test has been completed.
 * <p/>
 * <b>Beware:</b> If you want to expect a mock does not receive any messages, by calling
 * {@link #setExpectedMessageCount(int)} with <tt>0</tt>, then take extra care, as <tt>0</tt> matches when the tests
 * start, so you need to set an assert period time to let the test run for a while to make sure there are still no
 * messages arrived; for that use {@link #setAssertPeriod(long)}. An alternative is to use
 * <a href="http://camel.apache.org/notifybuilder.html">NotifyBuilder</a>, and use the notifier to know when Camel is
 * done routing some messages, before you call the {@link #assertIsSatisfied()} method on the mocks. This allows you to
 * not use a fixed assertion period to speed up testing times.
 * <p/>
 * <b>Important:</b> If using {@link #expectedMessageCount(int)} and also
 * {@link #expectedBodiesReceived(java.util.List)} or {@link #expectedHeaderReceived(String, Object)} then the latter
 * overrides the number of expected messages based on the number of values provided in the bodies/headers.
 */
@UriEndpoint(firstVersion = "1.0.0", scheme = "mock", title = "Mock", syntax = "mock:name", producerOnly = true,
             remote = false, internal = true, category = { Category.CORE, Category.TESTING }, lenientProperties = true)
@BodyTypes(producerIn = @BodyType(Carrier.ANY), producerOut = @BodyType(Carrier.UNCHANGED))
public class MockEndpoint extends DefaultEndpoint
        implements BrowsableEndpoint, NotifyBuilderMatcher, AfterPropertiesConfigured {

    private static final Logger LOG = LoggerFactory.getLogger(MockEndpoint.class);

    // must be volatile so changes are visible between the thread which performs the assertions
    // and the threads which process the exchanges when routing messages in Camel
    protected volatile Processor reporter;

    private volatile Processor defaultProcessor;
    private volatile Map<Integer, Processor> processors;
    private volatile List<Exchange> receivedExchanges;
    private volatile List<Throwable> failures;
    private volatile List<Runnable> tests;
    private volatile CountDownLatch latch;
    private volatile AssertionError failFastAssertionError;
    private volatile int expectedMinimumCount;
    private volatile List<?> expectedBodyValues;
    private volatile List<Object> actualBodyValues;
    private volatile Map<String, Object> expectedHeaderValues;
    private volatile Map<String, Object> actualHeaderValues;
    private volatile Map<String, Object> expectedPropertyValues;
    private volatile Map<String, Object> expectedVariableValues;

    private final Lock lock = new ReentrantLock();
    private final AtomicInteger counter = new AtomicInteger();

    // the options as configured from the endpoint uri, which reset() restores
    private volatile boolean uriOptionsConfigured;
    private int uriExpectedCount;
    private long uriSleepForEmptyTest;
    private long uriResultWaitTime;
    private long uriResultMinimumWaitTime;
    private long uriAssertPeriod;
    private int uriRetainFirst;
    private int uriRetainLast;

    @UriPath(description = "The name of the mock endpoint. Each name is a separate endpoint with its own expectations"
                           + " and received messages.")
    @Metadata(required = true)
    private String name;
    @UriParam(label = "producer", defaultValue = "-1",
              description = "The number of messages that this endpoint must receive. assertIsSatisfied() waits up to"
                            + " resultWaitTime for them, and then checks that exactly this number arrived; a message that"
                            + " arrives after the check is not seen, unless assertPeriod is set. With 0, the check runs at"
                            + " once, so set sleepForEmptyTest or assertPeriod to give messages time to arrive. -1 sets no"
                            + " expectation on the number of messages. Expectations that set the messages, such as"
                            + " expectedBodiesReceived(), replace this value, and a dataset endpoint replaces it with the size"
                            + " of its DataSet.")
    private int expectedCount;
    @UriParam(label = "producer,advanced", javaType = "java.time.Duration",
              description = "The time in milliseconds that assertIsSatisfied() waits, when expectedCount is 0, before it"
                            + " checks that no message arrived. 0 checks at once.")
    private long sleepForEmptyTest;
    @UriParam(label = "producer,advanced", javaType = "java.time.Duration",
              description = "The maximum time in milliseconds that assertIsSatisfied() waits for the expected number of"
                            + " messages to arrive, before it checks the expectations. 0 waits 10 seconds."
                            + " MockEndpoint.assertIsSatisfied(context, timeout, unit) sets this option on each mock endpoint.")
    private long resultWaitTime;
    @UriParam(label = "producer,advanced", javaType = "java.time.Duration",
              description = "The minimum time in milliseconds that assertIsSatisfied() must wait for the expected number of"
                            + " messages: the assertion fails when they arrive sooner. It is checked only when the messages"
                            + " had not all arrived yet when assertIsSatisfied() was called. 0 turns it off.")
    private long resultMinimumWaitTime;
    @UriParam(label = "producer", javaType = "java.time.Duration",
              description = "The time in milliseconds that assertIsSatisfied() waits after the expectations are met, before"
                            + " it checks them all again. The first check passes as soon as the expected number of messages"
                            + " arrived, so a period is needed to detect messages that arrive afterwards, for example to"
                            + " assert that exactly 5 messages arrive, or with expectedCount 0 that none arrive. 0 checks only"
                            + " once.")
    private long assertPeriod;
    @UriParam(label = "producer,advanced", defaultValue = "-1",
              description = "The number of the first received Exchanges that this endpoint keeps, to save memory in tests"
                            + " with many messages. The endpoint still counts every message, so expectedCount works, but the"
                            + " expectations on the content of the messages (such as bodies and headers) look up the kept"
                            + " Exchanges by position, so they can only check the kept ones. Together with retainLast, the"
                            + " endpoint keeps the first and the last Exchanges; alone, it keeps none after the first ones. 0"
                            + " keeps none. -1 sets no limit, and the endpoint keeps every Exchange when retainLast is -1"
                            + " as well. A dataset endpoint keeps no Exchanges, so it ignores this option.")
    private int retainFirst;
    @UriParam(label = "producer,advanced", defaultValue = "-1",
              description = "The number of the last received Exchanges that this endpoint keeps, to save memory in tests"
                            + " with many messages. The endpoint still counts every message, so expectedCount works, but the"
                            + " expectations on the content of the messages (such as bodies and headers) look up the kept"
                            + " Exchanges by position, so they can only check the kept ones. Together with retainFirst, the"
                            + " endpoint keeps the first and the last Exchanges; alone, it keeps only the last ones. 0 keeps"
                            + " none. -1 sets no limit, and the endpoint keeps every Exchange when retainFirst is -1 as"
                            + " well. A dataset endpoint keeps no Exchanges, so it ignores this option.")
    private int retainLast;
    @UriParam(label = "producer,advanced",
              description = "The size of the groups for throughput logging: after each group of this many received"
                            + " messages, the endpoint logs at INFO level, with the logger"
                            + " org.apache.camel.component.mock:name, the number of messages received so far and the message"
                            + " rate. Must be a positive number. The components that extend mock apply it too, with their own"
                            + " logger name (dataset and dataset-test log with the endpoint URI); on a dataset endpoint it"
                            + " replaces the throughput logging by the reportCount of the DataSet.")
    private int reportGroup;
    @UriParam(label = "producer,advanced",
              description = "Whether to log each received message at INFO level, as one line formatted by the"
                            + " exchangeFormatter of the component.")
    private boolean log;
    @UriParam(label = "producer,advanced", defaultValue = "true",
              description = "Whether to check the expectations on each message as it arrives (the expectations that check"
                            + " each message, such as on bodies and headers), so that assertIsSatisfied() fails at the first"
                            + " failed expectation without waiting for the remaining messages. When false, assertIsSatisfied()"
                            + " waits for all the expected messages (up to resultWaitTime) and then checks the expectations.")
    private boolean failFast = true;
    @UriParam(label = "producer,advanced", defaultValue = "true",
              description = "Whether to keep a copy of each received Exchange, instead of the Exchange itself. The copy has"
                            + " its own message, headers and exchange properties (the body object is shared), so changes that"
                            + " the route makes after this endpoint do not affect the received Exchanges and the expectations."
                            + " Set to false to save memory. A dataset endpoint turns it off unless set.")
    private boolean copyOnExchange = true;
    @UriParam(label = "advanced", defaultValue = "100",
              description = "Has no effect on this endpoint: it does not limit the Exchanges that it keeps by this option"
                            + " (use retainFirst and retainLast). The value is only reported as the browse limit, for example"
                            + " in JMX.")
    @Metadata(deprecationNote = "Has no effect on this endpoint. Use retainFirst and retainLast to limit the Exchanges that"
                                + " it keeps.")
    @Deprecated
    private int browseLimit = 100;

    public MockEndpoint() {
        reset();
    }

    public MockEndpoint(String endpointUri, Component component) {
        super(endpointUri, component);
        reset();
    }

    @Override
    public boolean isRemote() {
        return false;
    }

    /**
     * A helper method to resolve the mock endpoint of the given URI on the given context
     *
     * @param  context the camel context to try to resolve the mock endpoint from
     * @param  uri     the uri of the endpoint to resolve
     * @return         the endpoint
     */
    public static MockEndpoint resolve(CamelContext context, String uri) {
        return CamelContextHelper.getMandatoryEndpoint(context, uri, MockEndpoint.class);
    }

    public static void assertWait(long timeout, TimeUnit unit, MockEndpoint... endpoints) throws InterruptedException {
        StopWatch watch = new StopWatch();
        long left = unit.toMillis(timeout);
        for (MockEndpoint endpoint : endpoints) {
            if (!endpoint.await(left, TimeUnit.MILLISECONDS)) {
                throw new AssertionError(
                        "Timeout waiting for endpoints to receive enough messages. " + endpoint.getEndpointUri()
                                         + " timed out.");
            }
            left = left - watch.taken();
            if (left <= 0) {
                left = 0;
            }
        }
    }

    public static void assertIsSatisfied(long timeout, TimeUnit unit, MockEndpoint... endpoints) throws InterruptedException {
        assertWait(timeout, unit, endpoints);
        for (MockEndpoint endpoint : endpoints) {
            endpoint.assertIsSatisfied();
        }
    }

    public static void assertIsSatisfied(MockEndpoint... endpoints) throws InterruptedException {
        for (MockEndpoint endpoint : endpoints) {
            endpoint.assertIsSatisfied();
        }
    }

    /**
     * Asserts that all the expectations on any {@link MockEndpoint} instances registered in the given context are valid
     *
     * @param context the camel context used to find all the available endpoints to be asserted
     */
    public static void assertIsSatisfied(CamelContext context) throws InterruptedException {
        ObjectHelper.notNull(context, "camelContext");
        Collection<Endpoint> endpoints = context.getEndpoints();
        for (Endpoint endpoint : endpoints) {
            // if the endpoint was intercepted, we should get the delegate
            if (endpoint instanceof InterceptSendToEndpoint interceptSendToEndpoint) {
                endpoint = interceptSendToEndpoint.getOriginalEndpoint();
            }
            if (endpoint instanceof MockEndpoint mockEndpoint) {
                mockEndpoint.assertIsSatisfied();
            }
        }
    }

    /**
     * Asserts that all the expectations on any {@link MockEndpoint} instances registered in the given context are valid
     *
     * @param context the camel context used to find all the available endpoints to be asserted
     * @param timeout timeout
     * @param unit    time unit
     */
    public static void assertIsSatisfied(CamelContext context, long timeout, TimeUnit unit) throws InterruptedException {
        ObjectHelper.notNull(context, "camelContext");
        ObjectHelper.notNull(unit, "unit");
        Collection<Endpoint> endpoints = context.getEndpoints();
        long millis = unit.toMillis(timeout);
        for (Endpoint endpoint : endpoints) {
            // if the endpoint was intercepted, we should get the delegate
            if (endpoint instanceof InterceptSendToEndpoint interceptSendToEndpoint) {
                endpoint = interceptSendToEndpoint.getOriginalEndpoint();
            }
            if (endpoint instanceof MockEndpoint mockEndpoint) {
                mockEndpoint.setResultWaitTime(millis);
                mockEndpoint.assertIsSatisfied();
            }
        }
    }

    /**
     * Sets the assertion period on all the expectations on any {@link MockEndpoint} instances registered in the given
     * context.
     *
     * @param context the camel context used to find all the available endpoints
     * @param period  the period in millis
     */
    public static void setAssertPeriod(CamelContext context, long period) {
        ObjectHelper.notNull(context, "camelContext");
        Collection<Endpoint> endpoints = context.getEndpoints();
        for (Endpoint endpoint : endpoints) {
            // if the endpoint was intercepted, we should get the delegate
            if (endpoint instanceof InterceptSendToEndpoint interceptSendToEndpoint) {
                endpoint = interceptSendToEndpoint.getOriginalEndpoint();
            }
            if (endpoint instanceof MockEndpoint mockEndpoint) {
                mockEndpoint.setAssertPeriod(period);
            }
        }
    }

    /**
     * Reset all mock endpoints
     *
     * @param context the camel context used to find all the available endpoints to reset
     */
    public static void resetMocks(CamelContext context) {
        ObjectHelper.notNull(context, "camelContext");
        Collection<Endpoint> endpoints = context.getEndpoints();
        for (Endpoint endpoint : endpoints) {
            // if the endpoint was intercepted, we should get the delegate
            if (endpoint instanceof InterceptSendToEndpoint interceptSendToEndpoint) {
                endpoint = interceptSendToEndpoint.getOriginalEndpoint();
            }
            if (endpoint instanceof MockEndpoint mockEndpoint) {
                mockEndpoint.reset();
            }
        }
    }

    public static void expectsMessageCount(int count, MockEndpoint... endpoints) {
        for (MockEndpoint endpoint : endpoints) {
            endpoint.setExpectedMessageCount(count);
        }
    }

    @Override
    public List<Exchange> getExchanges() {
        return getReceivedExchanges();
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        throw new UnsupportedOperationException("You cannot consume from this endpoint");
    }

    @Override
    public Producer createProducer() throws Exception {
        return new DefaultAsyncProducer(this) {
            public boolean process(Exchange exchange, AsyncCallback callback) {
                onExchange(exchange);
                callback.done(true);
                return true;
            }
        };
    }

    public void reset() {
        safeLatchReset();
        expectedCount = -1;
        counter.set(0);
        defaultProcessor = null;
        processors = new HashMap<>();
        receivedExchanges = new CopyOnWriteArrayList<>();
        failures = new CopyOnWriteArrayList<>();
        tests = new CopyOnWriteArrayList<>();
        failFastAssertionError = null;
        sleepForEmptyTest = 0;
        resultWaitTime = 0;
        resultMinimumWaitTime = 0L;
        assertPeriod = 0L;
        expectedMinimumCount = -1;
        expectedBodyValues = null;
        actualBodyValues = new ArrayList<>();
        expectedHeaderValues = null;
        actualHeaderValues = null;
        expectedPropertyValues = null;
        expectedVariableValues = null;
        retainFirst = -1;
        retainLast = -1;
        if (uriOptionsConfigured) {
            // keep the options that were configured in the endpoint uri
            setExpectedMessageCount(uriExpectedCount);
            sleepForEmptyTest = uriSleepForEmptyTest;
            resultWaitTime = uriResultWaitTime;
            resultMinimumWaitTime = uriResultMinimumWaitTime;
            assertPeriod = uriAssertPeriod;
            retainFirst = uriRetainFirst;
            retainLast = uriRetainLast;
        }
    }

    @Override
    public void afterPropertiesConfigured(CamelContext camelContext) {
        // remember the options configured from the endpoint uri, so reset() can restore them
        uriExpectedCount = expectedCount;
        uriSleepForEmptyTest = sleepForEmptyTest;
        uriResultWaitTime = resultWaitTime;
        uriResultMinimumWaitTime = resultMinimumWaitTime;
        uriAssertPeriod = assertPeriod;
        uriRetainFirst = retainFirst;
        uriRetainLast = retainLast;
        uriOptionsConfigured = true;
    }

    @Override
    protected void doInit() throws Exception {
        super.doInit();
        if (reportGroup < 0) {
            throw new IllegalArgumentException("The reportGroup option must be a positive number, was: " + reportGroup);
        }
        if (reporter == null && reportGroup > 0) {
            // the mock component creates its reporter when it creates the endpoint, the components that extend it do not
            reporter = new ThroughputLogger(new CamelLogger(URISupport.sanitizeUri(getEndpointUri())), reportGroup);
        }
    }

    // Testing API
    // -------------------------------------------------------------------------

    /**
     * Handles the incoming exchange.
     * <p/>
     * This method turns this mock endpoint into a bean which you can use in the Camel routes, which allows you to
     * inject MockEndpoint as beans in your routes and use the features of the mock to control the bean.
     *
     * @param  exchange  the exchange
     * @throws Exception can be thrown
     */
    @Handler
    public void handle(Exchange exchange) throws Exception {
        onExchange(exchange);
    }

    /**
     * Set the processor that will be invoked when the index message is received.
     */
    public void whenExchangeReceived(int index, Processor processor) {
        this.processors.put(index, processor);
    }

    /**
     * Set the processor that will be invoked when some message is received.
     *
     * This processor could be overwritten by {@link #whenExchangeReceived(int, Processor)} method.
     */
    public void whenAnyExchangeReceived(Processor processor) {
        this.defaultProcessor = processor;
    }

    /**
     * Set the expression which value will be set to the message body
     *
     * @param expression expression used to set the message body
     */
    public void returnReplyBody(Expression expression) {
        this.defaultProcessor = new Processor() {
            private boolean initDone;

            @Override
            public void process(Exchange exchange) {
                if (!initDone) {
                    expression.init(exchange.getContext());
                    initDone = true;
                }
                Object exp = expression.evaluate(exchange, Object.class);
                exchange.getMessage().setBody(exp);
            }
        };
    }

    /**
     * Set the expression which value will be set to the message header
     *
     * @param headerName that will be set value
     * @param expression expression used to set the message header
     */
    public void returnReplyHeader(String headerName, Expression expression) {
        this.defaultProcessor = new Processor() {
            private boolean initDone;

            @Override
            public void process(Exchange exchange) {
                if (!initDone) {
                    expression.init(exchange.getContext());
                    initDone = true;
                }
                Object exp = expression.evaluate(exchange, Object.class);
                exchange.getMessage().setHeader(headerName, exp);
            }
        };
    }

    /**
     * Validates that all the available expectations on this endpoint are satisfied; or throw an exception
     */
    public void assertIsSatisfied() throws InterruptedException {
        assertIsSatisfied(sleepForEmptyTest);
    }

    /**
     * Validates that all the available expectations on this endpoint are satisfied; or throw an exception
     *
     * @param timeoutForEmptyEndpoints the timeout in milliseconds that we should wait for the test to be true
     */
    public void assertIsSatisfied(long timeoutForEmptyEndpoints) throws InterruptedException {
        LOG.info("Asserting: {} is satisfied", this);
        doAssertIsSatisfied(timeoutForEmptyEndpoints);
        if (assertPeriod > 0) {
            // if an assertion period was set, then re-assert again to ensure the assertion is still valid
            Thread.sleep(assertPeriod);
            LOG.info("Re-asserting: {} is satisfied after {} millis", this, assertPeriod);
            // do not use timeout when we re-assert
            doAssertIsSatisfied(0);
        }
    }

    protected void doAssertIsSatisfied(long timeoutForEmptyEndpoints) throws InterruptedException {
        if (expectedCount == 0) {
            if (timeoutForEmptyEndpoints > 0) {
                LOG.debug("Sleeping for: {} millis to check there really are no messages received", timeoutForEmptyEndpoints);
                Thread.sleep(timeoutForEmptyEndpoints);
            }
            assertEquals("Received message count", expectedCount, getReceivedCounter());
        } else if (expectedCount > 0) {
            if (expectedCount != getReceivedCounter()) {
                waitForCompleteLatch();
            }
            if (failFastAssertionError == null) {
                assertEquals("Received message count", expectedCount, getReceivedCounter());
            }
        } else if (expectedMinimumCount > 0 && getReceivedCounter() < expectedMinimumCount) {
            waitForCompleteLatch();
        }

        if (failFastAssertionError != null) {
            throw failFastAssertionError;
        }

        if (expectedMinimumCount >= 0) {
            int receivedCounter = getReceivedCounter();
            assertTrue("Received message count " + receivedCounter + ", expected at least " + expectedMinimumCount,
                    expectedMinimumCount <= receivedCounter);
        }

        runTests();

        evalFailures();
    }

    private void evalFailures() {
        for (Throwable failure : failures) {
            if (failure != null) {
                LOG.error("Caught exception on {} due to: {}", getEndpointUri(), failure.getMessage(), failure);
                fail(failure);
            }
        }
    }

    private void runTests() {
        for (Runnable test : tests) {
            // skip tasks which we have already been running in fail fast mode
            boolean skip = failFast && test instanceof AssertionTask;
            if (!skip) {
                test.run();
            }
        }
    }

    /**
     * Validates that the assertions fail on this endpoint
     */
    public void assertIsNotSatisfied() throws InterruptedException {
        boolean failed = false;
        try {
            assertIsSatisfied();
            // did not throw expected error... fail!
            failed = true;
        } catch (AssertionError e) {
            if (LOG.isDebugEnabled()) {
                // log incl stacktrace
                LOG.debug("Caught expected failure: {}", e.getMessage(), e);
            } else {
                LOG.info("Caught expected failure: {}", e.getMessage());
            }
        }
        if (failed) {
            // fail() throws the AssertionError to indicate the test failed.
            fail("Expected assertion failure but test succeeded!");
        }
    }

    /**
     * Validates that the assertions fail on this endpoint with the expected error message
     *
     * @param expectedErrorString the message of the assertion failure error
     */
    public void assertIsNotSatisfied(String expectedErrorString) throws InterruptedException {
        boolean failed = false;
        try {
            assertIsSatisfied();
            // did not throw error... fail!
            failed = true;
        } catch (AssertionError e) {
            String actualErrorString = e.getMessage();
            if (actualErrorString.contains(expectedErrorString)) {
                if (LOG.isDebugEnabled()) {
                    // log incl stacktrace
                    LOG.debug("Caught expected failure: {}", e.getMessage(), e);
                } else {
                    LOG.info("Caught expected failure: {}", e.getMessage());
                }
            } else {
                // did not throw expected error... fail!
                fail(e);
            }

        }
        if (failed) {
            // fail() throws the AssertionError to indicate the test failed.
            fail("Expected assertion failure but test succeeded!");
        }
    }

    /**
     * Validates that the assertions fail on this endpoint
     *
     * @param timeoutForEmptyEndpoints the timeout in milliseconds that we should wait for the test to be true
     */
    public void assertIsNotSatisfied(long timeoutForEmptyEndpoints) throws InterruptedException {
        boolean failed = false;
        try {
            assertIsSatisfied(timeoutForEmptyEndpoints);
            // did not throw expected error... fail!
            failed = true;
        } catch (AssertionError e) {
            if (LOG.isDebugEnabled()) {
                // log incl stacktrace
                LOG.debug("Caught expected failure: {}", e.getMessage(), e);
            } else {
                LOG.info("Caught expected failure: {}", e.getMessage());
            }
        }
        if (failed) {
            // fail() throws the AssertionError to indicate the test failed.
            fail("Expected assertion failure but test succeeded!");
        }
    }

    /**
     * Specifies the expected number of message exchanges that should be received by this endpoint
     *
     * If you want to assert that <b>exactly</b> n messages arrive to this mock endpoint, then see also the
     * {@link #setAssertPeriod(long)} method for further details.
     *
     * @param expectedCount the number of message exchanges that should be expected by this endpoint
     * @see                 #setAssertPeriod(long)
     */
    public void expectedMessageCount(int expectedCount) {
        setExpectedMessageCount(expectedCount);
    }

    public long getAssertPeriod() {
        return assertPeriod;
    }

    /**
     * The time in milliseconds that assertIsSatisfied() waits after the expectations are met, before it checks them all
     * again. The first check passes as soon as the expected number of messages arrived, so a period is needed to detect
     * messages that arrive afterwards, for example to assert that exactly 5 messages arrive, or with expectedCount 0
     * that none arrive. 0 checks only once.
     *
     * @param period grace period in millis
     */
    public void setAssertPeriod(long period) {
        this.assertPeriod = period;
    }

    /**
     * Specifies the minimum number of expected message exchanges that should be received by this endpoint
     *
     * @param expectedCount the number of message exchanges that should be expected by this endpoint
     */
    public void expectedMinimumMessageCount(int expectedCount) {
        setMinimumExpectedMessageCount(expectedCount);
    }

    /**
     * Sets an expectation that the given header name & value are received by this endpoint
     * <p/>
     * You can set multiple expectations for different header names. If you set a value of <tt>null</tt> that means we
     * accept either the header is absent, or its value is <tt>null</tt>
     */
    public void expectedHeaderReceived(final String name, final Object value) {
        if (expectedMinimumCount == -1 && expectedCount <= 0) {
            expectedMinimumMessageCount(1);
        }
        if (expectedHeaderValues == null) {
            HeadersMapFactory factory = getCamelContext().getCamelContextExtension().getHeadersMapFactory();
            if (factory != null) {
                expectedHeaderValues = factory.newMap();
            } else {
                // should not really happen but some tests don't start camel context
                expectedHeaderValues = new HashMap<>();
            }
            // we just want to expect to be called once
            expects(new MockAssertionTask());
        }
        expectedHeaderValues.put(name, value);
    }

    /**
     * Sets an expectation that the messages received by this endpoint have no header
     */
    public void expectedNoHeaderReceived() {
        if (expectedMinimumCount == -1 && expectedCount <= 0) {
            expectedMinimumMessageCount(1);
        }
        // we just wants to expect to be called once
        expects(new AssertionTask() {
            @Override
            public void assertOnIndex(int i) {
                Exchange exchange = getReceivedExchange(i);

                assertFalse("Exchange " + i + " has headers", exchange.getIn().hasHeaders());
            }

            public void run() {
                for (int i = 0; i < getReceivedExchanges().size(); i++) {
                    assertOnIndex(i);
                }
            }
        });
    }

    /**
     * Adds an expectation that this endpoint receives the given header values in any order.
     * <p/>
     * <b>Important:</b> The number of values must match the expected number of messages, so if you expect three
     * messages, then there must be three values.
     * <p/>
     * <b>Important:</b> This overrides any previous set value using {@link #expectedMessageCount(int)}
     */
    public void expectedHeaderValuesReceivedInAnyOrder(final String name, final List<?> values) {
        expectedMessageCount(values.size());

        expects(() -> {
            // these are the expected values to find
            final Set<Object> actualHeaderValues = new CopyOnWriteArraySet<>(values);

            for (int i = 0; i < getReceivedExchanges().size(); i++) {
                Exchange exchange = getReceivedExchange(i);

                Object actualValue = exchange.getIn().getHeader(name);
                for (Object expectedValue : actualHeaderValues) {
                    actualValue = extractActualValue(exchange, actualValue, expectedValue);
                    // remove any found values
                    actualHeaderValues.remove(actualValue);
                }
            }

            // should be empty, as we should find all the values
            assertTrue("Expected " + values.size() + " headers with key[" + name + "], received "
                       + (values.size() - actualHeaderValues.size())
                       + " headers. Expected header values: " + actualHeaderValues,
                    actualHeaderValues.isEmpty());
        });
    }

    /**
     * Adds an expectation that this endpoint receives the given header values in any order
     * <p/>
     * <b>Important:</b> The number of values must match the expected number of messages, so if you expect three
     * messages, then there must be three values.
     * <p/>
     * <b>Important:</b> This overrides any previous set value using {@link #expectedMessageCount(int)}
     */
    public void expectedHeaderValuesReceivedInAnyOrder(String name, Object... values) {
        List<Object> valueList = new ArrayList<>(Arrays.asList(values));
        expectedHeaderValuesReceivedInAnyOrder(name, valueList);
    }

    /**
     * Sets an expectation that the given variable name & value are received by this endpoint
     * <p/>
     * You can set multiple expectations for different variable names. If you set a value of <tt>null</tt> that means we
     * accept either the variable is absent, or its value is <tt>null</tt>
     */
    public void expectedVariableReceived(final String name, final Object value) {
        if (expectedVariableValues == null) {
            expectedVariableValues = new HashMap<>();
        }
        expectedVariableValues.put(name, value);

        expects(new AssertionTask() {
            @Override
            public void assertOnIndex(int i) {
                Exchange exchange = getReceivedExchange(i);
                for (Map.Entry<String, Object> entry : expectedVariableValues.entrySet()) {
                    String key = entry.getKey();
                    Object expectedValue = entry.getValue();

                    // we accept that an expectedValue of null also means that the variable may be absent
                    Object actualValue = null;
                    if (expectedValue != null) {
                        actualValue = exchange.getVariable(key);
                        boolean hasKey = actualValue != null;
                        assertTrue("No variable with name " + key + " found for message: " + i, hasKey);
                    }

                    actualValue = extractActualValue(exchange, actualValue, expectedValue);
                    assertEquals("Variable with name " + key + " for message: " + i, expectedValue, actualValue);
                }
            }

            public void run() {
                for (int i = 0; i < getReceivedExchanges().size(); i++) {
                    assertOnIndex(i);
                }
            }
        });
    }

    /**
     * Adds an expectation that this endpoint receives the given variable values in any order.
     * <p/>
     * <b>Important:</b> The number of variable must match the expected number of messages, so if you expect three
     * messages, then there must be three values.
     * <p/>
     * <b>Important:</b> This overrides any previous set value using {@link #expectedMessageCount(int)}
     */
    public void expectedVariableValuesReceivedInAnyOrder(final String name, final List<?> values) {
        expectedMessageCount(values.size());

        expects(() -> {
            // these are the expected values to find
            final Set<Object> actualVariableValues = new CopyOnWriteArraySet<>(values);

            for (int i = 0; i < getReceivedExchanges().size(); i++) {
                Exchange exchange = getReceivedExchange(i);

                Object actualValue = exchange.getVariable(name);
                for (Object expectedValue : actualVariableValues) {
                    actualValue = extractActualValue(exchange, actualValue, expectedValue);
                    // remove any found values
                    actualVariableValues.remove(actualValue);
                }
            }

            // should be empty, as we should find all the values
            assertTrue("Expected " + values.size() + " variables with key[" + name + "], received "
                       + (values.size() - actualVariableValues.size())
                       + " variables. Expected variable values: " + actualVariableValues,
                    actualVariableValues.isEmpty());
        });
    }

    /**
     * Adds an expectation that this endpoint receives the given variable values in any order
     * <p/>
     * <b>Important:</b> The number of values must match the expected number of messages, so if you expect three
     * messages, then there must be three values.
     * <p/>
     * <b>Important:</b> This overrides any previous set value using {@link #expectedMessageCount(int)}
     */
    public void expectedVariableValuesReceivedInAnyOrder(String name, Object... values) {
        List<Object> valueList = new ArrayList<>(Arrays.asList(values));
        expectedVariableValuesReceivedInAnyOrder(name, valueList);
    }

    /**
     * Sets an expectation that the given property name & value are received by this endpoint
     * <p/>
     * You can set multiple expectations for different property names. If you set a value of <tt>null</tt> that means we
     * accept either the property is absent, or its value is <tt>null</tt>
     */
    public void expectedPropertyReceived(final String name, final Object value) {
        if (expectedPropertyValues == null) {
            expectedPropertyValues = new HashMap<>();
        }
        expectedPropertyValues.put(name, value);

        expects(new AssertionTask() {
            @Override
            public void assertOnIndex(int i) {
                Exchange exchange = getReceivedExchange(i);
                for (Map.Entry<String, Object> entry : expectedPropertyValues.entrySet()) {
                    String key = entry.getKey();
                    Object expectedValue = entry.getValue();

                    // we accept that an expectedValue of null also means that the property may be absent
                    Object actualValue = null;
                    if (expectedValue != null) {
                        actualValue = exchange.getProperty(key);
                        boolean hasKey = actualValue != null;
                        assertTrue("No property with name " + key + " found for message: " + i, hasKey);
                    }

                    actualValue = extractActualValue(exchange, actualValue, expectedValue);
                    assertEquals("Property with name " + key + " for message: " + i, expectedValue, actualValue);
                }
            }

            public void run() {
                for (int i = 0; i < getReceivedExchanges().size(); i++) {
                    assertOnIndex(i);
                }
            }
        });
    }

    /**
     * Adds an expectation that this endpoint receives the given property values in any order.
     * <p/>
     * <b>Important:</b> The number of values must match the expected number of messages, so if you expect three
     * messages, then there must be three values.
     * <p/>
     * <b>Important:</b> This overrides any previous set value using {@link #expectedMessageCount(int)}
     */
    public void expectedPropertyValuesReceivedInAnyOrder(final String name, final List<?> values) {
        expectedMessageCount(values.size());

        expects(() -> {
            // these are the expected values to find
            final Set<Object> actualPropertyValues = new CopyOnWriteArraySet<>(values);

            for (int i = 0; i < getReceivedExchanges().size(); i++) {
                Exchange exchange = getReceivedExchange(i);

                Object actualValue = exchange.getProperty(name);
                for (Object expectedValue : actualPropertyValues) {
                    actualValue = extractActualValue(exchange, actualValue, expectedValue);
                    // remove any found values
                    actualPropertyValues.remove(actualValue);
                }
            }

            // should be empty, as we should find all the values
            assertTrue("Expected " + values.size() + " properties with key[" + name + "], received "
                       + (values.size() - actualPropertyValues.size())
                       + " properties. Expected property values: " + actualPropertyValues,
                    actualPropertyValues.isEmpty());
        });
    }

    /**
     * Adds an expectation that this endpoint receives the given property values in any order
     * <p/>
     * <b>Important:</b> The number of values must match the expected number of messages, so if you expect three
     * messages, then there must be three values.
     * <p/>
     * <b>Important:</b> This overrides any previous set value using {@link #expectedMessageCount(int)}
     */
    public void expectedPropertyValuesReceivedInAnyOrder(String name, Object... values) {
        List<Object> valueList = new ArrayList<>(Arrays.asList(values));
        expectedPropertyValuesReceivedInAnyOrder(name, valueList);
    }

    /**
     * Adds an expectation that this endpoint receives the given body values in the specified order
     * <p/>
     * <b>Important:</b> The number of values must match the expected number of messages, so if you expect three
     * messages, then there must be three values.
     * <p/>
     * <b>Important:</b> This overrides any previous set value using {@link #expectedMessageCount(int)}
     */
    public void expectedBodiesReceived(final List<?> bodies) {
        expectedMessageCount(bodies.size());
        this.expectedBodyValues = bodies;
        this.actualBodyValues = new ArrayList<>();

        expects(new AssertionTask() {
            @Override
            public void assertOnIndex(int i) {
                Exchange exchange = getReceivedExchange(i);

                Object expectedBody = expectedBodyValues.get(i);
                Object actualBody = null;
                if (i < actualBodyValues.size()) {
                    actualBody = actualBodyValues.get(i);
                }
                actualBody = extractActualValue(exchange, actualBody, expectedBody);

                assertEquals("Body of message: " + i, expectedBody, actualBody);
            }

            public void run() {
                for (int i = 0; i < expectedBodyValues.size(); i++) {
                    assertOnIndex(i);
                }
            }
        });
    }

    private Object extractActualValue(Exchange exchange, Object actualValue, Object expectedValue) {
        if (actualValue == null) {
            return null;
        }

        if (expectedValue != null) {
            String from = actualValue.getClass().getName();
            String to = expectedValue.getClass().getName();
            actualValue = getCamelContext().getTypeConverter().convertTo(expectedValue.getClass(), exchange, actualValue);
            assertTrue("There is no type conversion possible from " + from + " to " + to, actualValue != null);
        }
        return actualValue;
    }

    /**
     * Sets an expectation that the given predicates matches the received messages by this endpoint
     */
    public void expectedMessagesMatches(Predicate... predicates) {
        for (int i = 0; i < predicates.length; i++) {
            final int messageIndex = i;
            final Predicate predicate = predicates[i];
            final AssertionClause clause = new AssertionClauseTask(this) {
                @Override
                public void assertOnIndex(int index) {
                    if (messageIndex == index) {
                        addPredicate(predicate);
                        applyAssertionOn(MockEndpoint.this, index, assertExchangeReceived(index));
                    }
                }

                public void run() {
                    for (int i = 0; i < getReceivedExchanges().size(); i++) {
                        assertOnIndex(i);
                    }
                }
            };
            expects(clause);
        }
    }

    /**
     * Sets an expectation that the given body values are received by this endpoint
     * <p/>
     * <b>Important:</b> The number of bodies must match the expected number of messages, so if you expect three
     * messages, then there must be three bodies.
     * <p/>
     * <b>Important:</b> This overrides any previous set value using {@link #expectedMessageCount(int)}
     */
    public void expectedBodiesReceived(Object... bodies) {
        List<Object> bodyList = new ArrayList<>(Arrays.asList(bodies));
        expectedBodiesReceived(bodyList);
    }

    /**
     * Sets an expectation that the given String body values are received by this endpoint in the specified order.
     * <p/>
     * <b>Important:</b> The number of bodies must match the expected number of messages, so if you expect three
     * messages, then there must be three bodies.
     * <p/>
     * <b>Important:</b> This overrides any previous set value using {@link #expectedMessageCount(int)}
     */
    public void expectedBodiesReceived(String... bodies) {
        List<Object> bodyList = new ArrayList<>(Arrays.asList(bodies));
        expectedBodiesReceived(bodyList);
    }

    /**
     * Adds an expectation that the given body value are received by this endpoint
     * <p/>
     * The expected body is given as an expression, for example <tt>expectedBodyReceived().constant("foo")</tt>.
     * <p/>
     * <b>Important:</b> This sets {@link #expectedMessageCount(int)} to 1.
     * <p/>
     * <b>Important:</b> Predicates such as <tt>isEqualTo</tt> or <tt>contains</tt> are not supported, and adding one
     * fails with an {@link AssertionError}. Use {@link #message(int)} or {@link #allMessages()} for predicates,
     * together with {@link #expectedMessageCount(int)}, which they do not set.
     */
    public AssertionClause expectedBodyReceived() {
        expectedMessageCount(1);
        final AssertionClause clause = new AssertionClauseTask(this) {
            @Override
            protected void addPredicate(Predicate predicate) {
                // the predicate would never be evaluated, so fail right away instead of letting the test pass
                fail("expectedBodyReceived() does not support predicates (isEqualTo, contains, isNull, ...)."
                     + " Use message(index) or allMessages() for predicates, together with expectedMessageCount,"
                     + " such as expectedMessageCount(1) and message(0).body().isEqualTo(...),"
                     + " or give the expected body as an expression, such as expectedBodyReceived().constant(...)"
                     + " or expectedBodyReceived().simple(...)");
            }

            @Override
            public void assertOnIndex(int index) {
                if (index == 0) {
                    Exchange exchange = getReceivedExchange(index);

                    Object actualBody = exchange.getIn().getBody();
                    Expression exp = createExpression(getCamelContext());
                    Object expectedBody = exp.evaluate(exchange, Object.class);

                    assertEquals("Body of message: " + index, expectedBody, actualBody);
                }
            }

            public void run() {
                assertOnIndex(0);
            }
        };
        expects(clause);
        return clause;
    }

    /**
     * Adds an expectation that this endpoint receives the given body values in any order
     * <p/>
     * <b>Important:</b> The number of bodies must match the expected number of messages, so if you expect three
     * messages, then there must be three bodies.
     * <p/>
     * <b>Important:</b> This overrides any previous set value using {@link #expectedMessageCount(int)}
     */
    public void expectedBodiesReceivedInAnyOrder(final List<?> bodies) {
        expectedMessageCount(bodies.size());
        this.expectedBodyValues = bodies;
        this.actualBodyValues = new ArrayList<>();

        expects(() -> {
            List<Object> actualBodyValuesSet = new ArrayList<>(actualBodyValues);
            for (int i = 0; i < expectedBodyValues.size(); i++) {
                getReceivedExchange(i);

                Object expectedBody = expectedBodyValues.get(i);
                assertTrue("Message with body " + expectedBody + " was expected but not found in " + actualBodyValuesSet,
                        actualBodyValuesSet.remove(expectedBody));
            }
        });
    }

    /**
     * Adds an expectation that this endpoint receives the given body values in any order
     * <p/>
     * <b>Important:</b> The number of bodies must match the expected number of messages, so if you expect three
     * messages, then there must be three bodies.
     * <p/>
     * <b>Important:</b> This overrides any previous set value using {@link #expectedMessageCount(int)}
     */
    public void expectedBodiesReceivedInAnyOrder(Object... bodies) {
        List<Object> bodyList = new ArrayList<>(Arrays.asList(bodies));
        expectedBodiesReceivedInAnyOrder(bodyList);
    }

    /**
     * Adds an expectation that a file exists with the given name
     *
     * @param name name of file, will cater for / and \ on different OS platforms
     */
    public void expectedFileExists(final Path name) {
        expectedFileExists(name.toString(), null);
    }

    /**
     * Adds an expectation that a file exists with the given name
     *
     * @param name name of file, will cater for / and \ on different OS platforms
     */
    public void expectedFileExists(final String name) {
        expectedFileExists(name, null);
    }

    /**
     * Adds an expectation that a file exists with the given name
     * <p/>
     * Will wait at most 5 seconds while checking for the existence of the file.
     *
     * @param name    name of file, will cater for / and \ on different OS platforms
     * @param content content of file to compare, can be <tt>null</tt> to not compare content
     */
    public void expectedFileExists(final Path name, final String content) {
        expectedFileExists(name.toString(), content);
    }

    /**
     * Adds an expectation that a file exists with the given name
     * <p/>
     * Will wait at most 5 seconds while checking for the existence of the file.
     *
     * @param name    name of file, will cater for / and \ on different OS platforms
     * @param content content of file to compare, can be <tt>null</tt> to not compare content
     */
    public void expectedFileExists(final String name, final String content) {
        final File file = new File(FileUtil.normalizePath(name));

        expects(() -> {
            // wait at most 5 seconds for the file to exists
            final long timeout = 5000;
            final StopWatch watch = new StopWatch();

            boolean stop = false;
            while (!stop && !file.exists()) {
                try {
                    Thread.sleep(50);
                } catch (InterruptedException e) {
                    LOG.warn("Interrupted while waiting for the file to exist");
                    Thread.currentThread().interrupt();
                }
                stop = watch.taken() > timeout;
            }

            assertTrue("The file should exists: " + name, file.exists());

            if (content != null) {
                String body = getCamelContext().getTypeConverter().convertTo(String.class, file);
                assertEquals("Content of file: " + name, content, body);
            }
        });
    }

    /**
     * Adds an expectation that messages received should have the given exchange pattern
     */
    public void expectedExchangePattern(final ExchangePattern exchangePattern) {
        expectedMessagesMatches(exchange -> exchange.getPattern().equals(exchangePattern));
    }

    /**
     * Adds an expectation that messages received should have ascending values of the given expression such as a user
     * generated counter value
     */
    public void expectsAscending(final Expression expression) {
        expects(new AssertionTask() {
            private boolean initDone;

            @Override
            public void assertOnIndex(int index) {
                if (!initDone) {
                    expression.init(getCamelContext());
                    initDone = true;
                }
                assertMessagesSorted(expression, true, index);
            }

            public void run() {
                if (!initDone) {
                    expression.init(getCamelContext());
                    initDone = true;
                }
                assertMessagesAscending(expression);
            }
        });
    }

    /**
     * Adds an expectation that messages received should have ascending values of the given expression such as a user
     * generated counter value
     * <p/>
     * The expression is given on the returned clause, for example <tt>expectsAscending().header("counter")</tt>.
     * <p/>
     * <b>Important:</b> Predicates such as <tt>isEqualTo</tt> or <tt>contains</tt> are not supported, and adding one
     * fails with an {@link AssertionError}. Use {@link #message(int)} or {@link #allMessages()} for predicates.
     */
    public AssertionClause expectsAscending() {
        final AssertionClause clause = new AssertionClauseTask(this) {
            @Override
            protected void addPredicate(Predicate predicate) {
                failPredicateNotSupported("expectsAscending");
            }

            @Override
            public void assertOnIndex(int index) {
                assertMessagesSorted(createExpression(getCamelContext()), true, index);
            }

            public void run() {
                assertMessagesAscending(createExpression(getCamelContext()));
            }
        };
        expects(clause);
        return clause;
    }

    /**
     * Adds an expectation that messages received should have descending values of the given expression such as a user
     * generated counter value
     */
    public void expectsDescending(final Expression expression) {
        expects(new AssertionTask() {
            private boolean initDone;

            @Override
            public void assertOnIndex(int index) {
                if (!initDone) {
                    expression.init(getCamelContext());
                    initDone = true;
                }
                assertMessagesSorted(expression, false, index);
            }

            public void run() {
                if (!initDone) {
                    expression.init(getCamelContext());
                    initDone = true;
                }
                assertMessagesDescending(expression);
            }
        });
    }

    /**
     * Adds an expectation that messages received should have descending values of the given expression such as a user
     * generated counter value
     * <p/>
     * The expression is given on the returned clause, for example <tt>expectsDescending().header("counter")</tt>.
     * <p/>
     * <b>Important:</b> Predicates such as <tt>isEqualTo</tt> or <tt>contains</tt> are not supported, and adding one
     * fails with an {@link AssertionError}. Use {@link #message(int)} or {@link #allMessages()} for predicates.
     */
    public AssertionClause expectsDescending() {
        final AssertionClause clause = new AssertionClauseTask(this) {
            @Override
            protected void addPredicate(Predicate predicate) {
                failPredicateNotSupported("expectsDescending");
            }

            @Override
            public void assertOnIndex(int index) {
                assertMessagesSorted(createExpression(getCamelContext()), false, index);
            }

            public void run() {
                assertMessagesDescending(createExpression(getCamelContext()));
            }
        };
        expects(clause);
        return clause;
    }

    /**
     * Adds an expectation that no duplicate messages should be received using the expression to determine the message
     * ID
     *
     * @param expression the expression used to create a unique message ID for message comparison (which could just be
     *                   the message payload if the payload can be tested for uniqueness using
     *                   {@link Object#equals(Object)} and {@link Object#hashCode()}
     */
    public void expectsNoDuplicates(final Expression expression) {
        expects(new AssertionTask() {
            private boolean initDone;
            private final Map<Object, Exchange> map = new HashMap<>();

            @Override
            public void assertOnIndex(int index) {
                if (!initDone) {
                    expression.init(getCamelContext());
                    initDone = true;
                }
                duplicateCheck(index, expression, map);
            }

            public void run() {
                if (!initDone) {
                    expression.init(getCamelContext());
                    initDone = true;
                }
                for (int i = 0; i < getReceivedExchanges().size(); i++) {
                    assertOnIndex(i);
                }
            }
        });
    }

    private void duplicateCheck(int index, Expression expression, Map<Object, Exchange> map) {
        List<Exchange> list = getReceivedExchanges();
        Exchange e2 = list.get(index);
        evalDuplicate(expression, e2, map, index);
    }

    private void evalDuplicate(Expression expression, Exchange e2, Map<Object, Exchange> map, int i) {
        Object key = expression.evaluate(e2, Object.class);
        Exchange e1 = map.get(key);
        if (e1 != null) {
            fail("Duplicate message found on message " + i + " has value: " + key + " for expression: " + expression
                 + ". Exchanges: " + e1 + " and " + e2);
        } else {
            map.put(key, e2);
        }
    }

    /**
     * Adds an expectation that no duplicate messages should be received using the expression to determine the message
     * ID
     * <p/>
     * The expression is given on the returned clause, for example <tt>expectsNoDuplicates().header("counter")</tt>.
     * <p/>
     * <b>Important:</b> Predicates such as <tt>isEqualTo</tt> or <tt>contains</tt> are not supported, and adding one
     * fails with an {@link AssertionError}. Use {@link #message(int)} or {@link #allMessages()} for predicates.
     */
    public AssertionClause expectsNoDuplicates() {
        final AssertionClause clause = new AssertionClauseTask(this) {
            private final Map<Object, Exchange> map = new HashMap<>();
            private Expression exp;

            @Override
            protected void addPredicate(Predicate predicate) {
                failPredicateNotSupported("expectsNoDuplicates");
            }

            @Override
            public void assertOnIndex(int index) {
                if (exp == null) {
                    exp = createExpression(getCamelContext());
                }
                duplicateCheck(index, exp, map);
            }

            public void run() {
                for (int i = 0; i < getReceivedExchanges().size(); i++) {
                    assertOnIndex(i);
                }
            }
        };
        expects(clause);
        return clause;
    }

    private void failPredicateNotSupported(String method) {
        // the clause only uses its expression, and would never evaluate the predicate, so fail right away, as the
        // test could pass without checking it
        fail(method + "() does not support predicates (isEqualTo, contains, isNull, ...)."
             + " Use message(index) or allMessages() for predicates, such as allMessages().header(...).isEqualTo(...),"
             + " and give only the expression to " + method + "(), such as " + method + "().header(...)"
             + " or " + method + "().body()");
    }

    /**
     * Asserts that the messages have ascending values of the given expression
     */
    public void assertMessagesAscending(Expression expression) {
        expression.init(getCamelContext());
        assertMessagesSorted(expression, true);
    }

    /**
     * Asserts that the messages have descending values of the given expression
     */
    public void assertMessagesDescending(Expression expression) {
        expression.init(getCamelContext());
        assertMessagesSorted(expression, false);
    }

    protected void assertMessagesSorted(Expression expression, boolean ascending) {
        List<Exchange> list = getReceivedExchanges();
        for (int i = 0; i < list.size(); i++) {
            assertMessagesSorted(expression, ascending, i);
        }
    }

    protected void assertMessagesSorted(Expression expression, boolean ascending, int index) {
        String type = ascending ? "ascending" : "descending";
        ExpressionComparator comparator = new ExpressionComparator(expression);

        int prev = index - 1;
        if (prev >= 0) {
            List<Exchange> list = getReceivedExchanges();
            Exchange e1 = list.get(prev);
            Exchange e2 = list.get(index);
            int result = comparator.compare(e1, e2);
            if (result == 0) {
                fail("Messages not " + type + ". Messages " + prev + " and " + index + " are equal with value: "
                     + expression.evaluate(e1, Object.class) + " for expression: " + expression + ". Exchanges: " + e1 + " and "
                     + e2);
            } else {
                if (!ascending) {
                    result = result * -1;
                }
                if (result > 0) {
                    fail("Messages not " + type + ". Message " + prev + " has value: " + expression.evaluate(e1, Object.class)
                         + " and message " + index + " has value: " + expression.evaluate(e2, Object.class)
                         + " for expression: "
                         + expression + ". Exchanges: " + e1 + " and " + e2);
                }
            }
        }
    }

    /**
     * Asserts among all the current received exchanges that there are no duplicate message
     *
     * @param expression the expression to use for duplication check
     */
    public void assertNoDuplicates(Expression expression) {
        expression.init(getCamelContext());
        Map<Object, Exchange> map = new HashMap<>();
        List<Exchange> list = getReceivedExchanges();
        for (int i = 0; i < list.size(); i++) {
            Exchange e2 = list.get(i);
            evalDuplicate(expression, e2, map, i);
        }
    }

    /**
     * Adds the expectation which will be invoked when enough messages are received
     */
    public void expects(Runnable runnable) {
        tests.add(runnable);
    }

    /**
     * Adds an assertion to the given message index
     *
     * @param  messageIndex the number of the message
     * @return              the assertion clause
     */
    public AssertionClause message(final int messageIndex) {
        final AssertionClause clause = new AssertionClauseTask(this) {
            @Override
            public void assertOnIndex(int index) {
                if (index == messageIndex) {
                    applyAssertionOn(MockEndpoint.this, index, assertExchangeReceived(index));
                }
            }

            public void run() {
                assertOnIndex(messageIndex);
            }
        };
        expects(clause);
        return clause;
    }

    /**
     * Adds an assertion to all the received messages
     *
     * @return the assertion clause
     */
    public AssertionClause allMessages() {
        final AssertionClause clause = new AssertionClauseTask(this) {
            @Override
            public void assertOnIndex(int index) {
                if (index < getReceivedExchanges().size()) {
                    applyAssertionOn(MockEndpoint.this, index, assertExchangeReceived(index));
                }
            }

            public void run() {
                for (int i = 0; i < getReceivedExchanges().size(); i++) {
                    assertOnIndex(i);
                }
            }
        };
        expects(clause);
        return clause;
    }

    /**
     * Asserts that the given index of message is received (starting at zero)
     */
    public Exchange assertExchangeReceived(int index) {
        int count = getReceivedCounter();
        assertTrue("Not enough messages received. Was: " + count, count > index);
        return getReceivedExchange(index);
    }

    @Override
    public void notifyBuilderOnExchange(Exchange exchange) {
        onExchange(exchange);
    }

    @Override
    public void notifyBuilderReset() {
        reset();
    }

    @Override
    public boolean notifyBuilderMatches() {
        if (failFastAssertionError != null) {
            // the test failed so we do not match
            return false;
        }

        for (Runnable test : tests) {
            // skip tasks which we have already been running in fail fast mode
            boolean skip = failFast && test instanceof AssertionTask;
            if (!skip) {
                try {
                    test.run();
                } catch (Exception e) {
                    // the test failed so we do not match
                    return false;
                }
            }
        }

        if (latch != null) {
            try {
                return latch.await(0, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw RuntimeCamelException.wrapRuntimeException(e);
            }
        } else {
            return true;
        }
    }

    // Properties
    // -------------------------------------------------------------------------

    public String getName() {
        return name;
    }

    /**
     * The name of the mock endpoint. Each name is a separate endpoint with its own expectations and received messages.
     */
    public void setName(String name) {
        this.name = name;
    }

    public List<Throwable> getFailures() {
        return failures;
    }

    public int getReceivedCounter() {
        return counter.get();
    }

    public List<Exchange> getReceivedExchanges() {
        return receivedExchanges;
    }

    public int getExpectedCount() {
        return expectedCount;
    }

    public long getSleepForEmptyTest() {
        return sleepForEmptyTest;
    }

    /**
     * The time in milliseconds that assertIsSatisfied() waits, when expectedCount is 0, before it checks that no
     * message arrived. 0 checks at once.
     *
     * @param sleepForEmptyTest the milliseconds to sleep for to determine that this endpoint really is empty
     */
    public void setSleepForEmptyTest(long sleepForEmptyTest) {
        this.sleepForEmptyTest = sleepForEmptyTest;
    }

    public long getResultWaitTime() {
        return resultWaitTime;
    }

    /**
     * The maximum time in milliseconds that assertIsSatisfied() waits for the expected number of messages to arrive,
     * before it checks the expectations. 0 waits 10 seconds. MockEndpoint.assertIsSatisfied(context, timeout, unit)
     * sets this option on each mock endpoint.
     */
    public void setResultWaitTime(long resultWaitTime) {
        this.resultWaitTime = resultWaitTime;
    }

    public long getResultMinimumWaitTime() {
        return resultMinimumWaitTime;
    }

    /**
     * The minimum time in milliseconds that assertIsSatisfied() must wait for the expected number of messages: the
     * assertion fails when they arrive sooner. It is checked only when the messages had not all arrived yet when
     * assertIsSatisfied() was called. 0 turns it off.
     */
    public void setResultMinimumWaitTime(long resultMinimumWaitTime) {
        this.resultMinimumWaitTime = resultMinimumWaitTime;
    }

    /**
     * The number of messages that this endpoint must receive. assertIsSatisfied() waits up to resultWaitTime for them,
     * and then checks that exactly this number arrived; a message that arrives after the check is not seen, unless
     * assertPeriod is set. With 0, the check runs at once, so set sleepForEmptyTest or assertPeriod to give messages
     * time to arrive. -1 sets no expectation on the number of messages. Expectations that set the messages, such as
     * expectedBodiesReceived(), replace this value, and a dataset endpoint replaces it with the size of its DataSet.
     *
     * @param expectedCount the number of message exchanges that should be expected by this endpoint
     * @see                 #setAssertPeriod(long)
     */
    public void setExpectedCount(int expectedCount) {
        setExpectedMessageCount(expectedCount);
    }

    /**
     * @see #setExpectedCount(int)
     */
    public void setExpectedMessageCount(int expectedCount) {
        this.expectedCount = expectedCount;
        if (expectedCount <= 0) {
            latch = null;
        } else {
            latch = new CountDownLatch(expectedCount);
        }
    }

    /**
     * Specifies the minimum number of expected message exchanges that should be received by this endpoint
     *
     * @param expectedCount the number of message exchanges that should be expected by this endpoint
     */
    public void setMinimumExpectedMessageCount(int expectedCount) {
        this.expectedMinimumCount = expectedCount;
        if (expectedCount <= 0) {
            latch = null;
        } else {
            latch = new CountDownLatch(expectedMinimumCount);
        }
    }

    public Processor getReporter() {
        return reporter;
    }

    /**
     * Allows a processor to added to the endpoint to report on progress of the test
     */
    public void setReporter(Processor reporter) {
        this.reporter = reporter;
    }

    public int getRetainFirst() {
        return retainFirst;
    }

    /**
     * The number of the first received Exchanges that this endpoint keeps, to save memory in tests with many messages.
     * The endpoint still counts every message, so expectedCount works, but the expectations on the content of the
     * messages (such as bodies and headers) look up the kept Exchanges by position, so they can only check the kept
     * ones. Together with retainLast, the endpoint keeps the first and the last Exchanges; alone, it keeps none after
     * the first ones. 0 keeps none. -1 sets no limit, and the endpoint keeps every Exchange when retainLast is -1 as
     * well. A dataset endpoint keeps no Exchanges, so it ignores this option.
     *
     * @param retainFirst to limit and only keep the first n'th received {@link Exchange}s, use <tt>0</tt> to not retain
     *                    any messages, or <tt>-1</tt> to retain all.
     * @see               #setRetainLast(int)
     */
    public void setRetainFirst(int retainFirst) {
        this.retainFirst = retainFirst;
    }

    public int getRetainLast() {
        return retainLast;
    }

    /**
     * The number of the last received Exchanges that this endpoint keeps, to save memory in tests with many messages.
     * The endpoint still counts every message, so expectedCount works, but the expectations on the content of the
     * messages (such as bodies and headers) look up the kept Exchanges by position, so they can only check the kept
     * ones. Together with retainFirst, the endpoint keeps the first and the last Exchanges; alone, it keeps only the
     * last ones. 0 keeps none. -1 sets no limit, and the endpoint keeps every Exchange when retainFirst is -1 as well.
     * A dataset endpoint keeps no Exchanges, so it ignores this option.
     *
     * @param retainLast to limit and only keep the last n'th received {@link Exchange}s, use <tt>0</tt> to not retain
     *                   any messages, or <tt>-1</tt> to retain all.
     * @see              #setRetainFirst(int)
     */
    public void setRetainLast(int retainLast) {
        this.retainLast = retainLast;
    }

    public int getReportGroup() {
        return reportGroup;
    }

    /**
     * The size of the groups for throughput logging: after each group of this many received messages, the endpoint logs
     * at INFO level, with the logger org.apache.camel.component.mock:name, the number of messages received so far and
     * the message rate. Must be a positive number. The components that extend mock apply it too, with their own logger
     * name (dataset and dataset-test log with the endpoint URI); on a dataset endpoint it replaces the throughput
     * logging by the reportCount of the DataSet.
     */
    public void setReportGroup(int reportGroup) {
        this.reportGroup = reportGroup;
    }

    public boolean isLog() {
        return log;
    }

    /**
     * Whether to log each received message at INFO level, as one line formatted by the exchangeFormatter of the
     * component.
     */
    public void setLog(boolean log) {
        this.log = log;
    }

    public boolean isCopyOnExchange() {
        return copyOnExchange;
    }

    /**
     * Whether to keep a copy of each received Exchange, instead of the Exchange itself. The copy has its own message,
     * headers and exchange properties (the body object is shared), so changes that the route makes after this endpoint
     * do not affect the received Exchanges and the expectations. Set to false to save memory. A dataset endpoint turns
     * it off unless set.
     */
    public void setCopyOnExchange(boolean copyOnExchange) {
        this.copyOnExchange = copyOnExchange;
    }

    public boolean isFailFast() {
        return failFast;
    }

    /**
     * Whether to check the expectations on each message as it arrives (the expectations that check each message, such
     * as on bodies and headers), so that assertIsSatisfied() fails at the first failed expectation without waiting for
     * the remaining messages. When false, assertIsSatisfied() waits for all the expected messages (up to
     * resultWaitTime) and then checks the expectations.
     */
    public void setFailFast(boolean failFast) {
        this.failFast = failFast;
    }

    @Override
    public int getBrowseLimit() {
        return browseLimit;
    }

    /**
     * Has no effect on this endpoint: it does not limit the Exchanges that it keeps by this option (use retainFirst and
     * retainLast). The value is only reported as the browse limit, for example in JMX.
     */
    @Override
    public void setBrowseLimit(int browseLimit) {
        this.browseLimit = browseLimit;
    }

    // Implementation methods
    // -------------------------------------------------------------------------

    @Override
    public MockComponent getComponent() {
        return (MockComponent) super.getComponent();
    }

    protected void onExchange(Exchange exchange) {
        lock.lock();
        try {
            if (log) {
                String line = getComponent().getExchangeFormatter().format(exchange);
                LOG.info("mock:{} received #{} -> {}", getName(), counter.get() + 1, line);
            }

            if (reporter != null) {
                reporter.process(exchange);
            }
            Exchange copy = exchange;
            if (copyOnExchange) {
                // copy the exchange so the mock stores the copy and not the actual exchange
                copy = ExchangeHelper.createCopy(exchange, true);
            }
            performAssertions(exchange, copy);

            if (failFast) {
                doFailFast();
            }
        } catch (AssertionError | Exception e) {
            // AssertionError extends java.lang.Error
            failures.add(e);
        } finally {
            // make sure latch is counted down to avoid test hanging forever
            if (latch != null) {
                latch.countDown();
            }
            lock.unlock();
        }
    }

    private void doFailFast() {
        // fail fast mode so check nth expectations as soon as possible
        int index = getReceivedCounter() - 1;
        for (Runnable test : tests) {
            // only assertion tasks can support fail fast mode
            if (test instanceof AssertionTask task) {
                try {
                    LOG.debug("Running assertOnIndex({}) on task: {}", index, task);
                    task.assertOnIndex(index);
                } catch (AssertionError e) {
                    failFastAssertionError = e;
                    // signal latch we are done as we are failing fast
                    LOG.debug("Assertion failed fast on {} received exchange due to {}", index, e.getMessage());
                    while (latch != null && latch.getCount() > 0) {
                        latch.countDown();
                    }
                    // we are failing fast
                    break;
                }
            }
        }
    }

    /**
     * Performs the assertions on the incoming exchange.
     *
     * @param  exchange  the actual exchange
     * @param  copy      a copy of the exchange (only store this)
     * @throws Exception can be thrown if something went wrong
     */
    protected void performAssertions(Exchange exchange, Exchange copy) throws Exception {
        final Message in = copy.getIn();

        if (expectedHeaderValues != null) {
            assertExpectedHeaderValues(in);
        }

        Object actualBody = in.getBody();

        if (expectedBodyValues != null) {
            actualBody = assertExpectedBodyValues(in, actualBody);
        }

        // let counter be 0 index-based in the logs
        if (LOG.isDebugEnabled()) {
            final String msg = buildLogMessage(getEndpointUri(), counter, copy, actualBody);
            LOG.debug(msg);
        }

        // record timestamp when exchange was received
        copy.setProperty(Exchange.RECEIVED_TIMESTAMP, new Date());

        // add a copy of the received exchange
        addReceivedExchange(copy);
        // and then increment counter after adding received exchange
        final int receivedCounter = counter.incrementAndGet();

        Processor processor = processors.get(receivedCounter) != null
                ? processors.get(receivedCounter) : defaultProcessor;

        if (processor != null) {
            tryProcessing(exchange, processor);
        }
    }

    private static void tryProcessing(Exchange exchange, Processor processor) {
        try {
            // must process the incoming exchange and NOT the copy as the idea
            // is the end user can manipulate the exchange
            processor.process(exchange);
        } catch (Exception e) {
            // set exceptions on exchange, so we can throw exceptions to simulate errors
            exchange.setException(e);
        }
    }

    private static String buildLogMessage(String endpontUri, AtomicInteger counter, Exchange copy, Object actualBody) {
        String msg = endpontUri + " >>>> " + counter + " : " + copy
                     + (actualBody != null ? " with body: " + actualBody : "null body");
        if (copy.getIn().hasHeaders()) {
            msg += " and headers:" + copy.getIn().getHeaders();
        }
        return msg;
    }

    private Object assertExpectedBodyValues(Message in, Object actualBody) {
        int index = actualBodyValues.size();
        if (expectedBodyValues.size() > index) {
            Object expectedBody = expectedBodyValues.get(index);
            if (expectedBody != null) {
                // prefer to convert body early, for example when using files
                // we need to read the content at this time
                Object body = in.getBody(expectedBody.getClass());
                if (body != null) {
                    actualBody = body;
                }
            }
            actualBodyValues.add(actualBody);
        }
        return actualBody;
    }

    private void assertExpectedHeaderValues(Message in) {
        if (actualHeaderValues == null) {
            HeadersMapFactory factory = getCamelContext().getCamelContextExtension().getHeadersMapFactory();
            if (factory != null) {
                actualHeaderValues = factory.newMap();
            } else {
                // should not really happen but some tests don't start camel context
                actualHeaderValues = new HashMap<>();
            }
        }
        if (in.hasHeaders()) {
            actualHeaderValues.putAll(in.getHeaders());
        }
    }

    /**
     * Adds the received exchange.
     *
     * @param copy a copy of the received exchange
     */
    protected void addReceivedExchange(Exchange copy) {
        if (isNotRetain()) {
            // do not retain any messages at all
            return;
        }

        if (retainAll()) {
            // no limitation so keep them all
            receivedExchanges.add(copy);
        } else {
            retainSome(copy);
        }
    }

    private void retainSome(Exchange copy) {
        // okay there is some sort of limitations, so figure out what to retain
        if (retainFirst > 0 && counter.get() < retainFirst) {
            // store a copy as it is within the retain first limitation
            receivedExchanges.add(copy);
        } else if (retainLast > 0) {
            // remove the oldest from the last retained boundary,
            int index = receivedExchanges.size() - retainLast;
            if (index >= 0) {
                // but must be outside the first range as well
                // otherwise we should not remove the oldest
                if (retainFirst <= 0 || retainFirst <= index) {
                    receivedExchanges.remove(index);
                }
            }
            // store a copy of the last nth received
            receivedExchanges.add(copy);
        }
    }

    private boolean retainAll() {
        return retainFirst < 0 && retainLast < 0;
    }

    private boolean isNotRetain() {
        return retainFirst == 0 && retainLast == 0;
    }

    /**
     * Reset the latch to {@code null} if it was not {@code null} but before, wait until the latch is released to ensure
     * that all expected messages are fully processed (until the latch countDown) to prevent conflicts with subsequent
     * tests.
     */
    private void safeLatchReset() {
        if (latch == null) {
            return;
        }
        try {
            waitForCompleteLatch(resultWaitTime);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        this.latch = null;
    }

    protected void waitForCompleteLatch() throws InterruptedException {
        if (latch == null) {
            fail("Should have a latch!");
        }

        StopWatch watch = new StopWatch();
        waitForCompleteLatch(resultWaitTime);
        long delta = watch.taken();
        LOG.debug("Took {} millis to complete latch", delta);

        // a fail fast error releases the latch early, so it must be reported instead of the minimum wait time
        if (failFastAssertionError == null && resultMinimumWaitTime > 0 && delta < resultMinimumWaitTime) {
            fail("Expected minimum " + resultMinimumWaitTime
                 + " millis waiting on the result, but was faster with " + delta + " millis.");
        }
    }

    protected void waitForCompleteLatch(long timeout) throws InterruptedException {
        // Wait for a default 10 seconds if resultWaitTime is not set
        long waitTime = timeout == 0 ? 10000L : timeout;

        // now let's wait for the results
        LOG.debug("Waiting on the latch for: {} millis", waitTime);
        if (!latch.await(waitTime, TimeUnit.MILLISECONDS)) {
            LOG.warn("The latch did not reach 0 within the specified time");
        }
    }

    protected void assertEquals(String message, int expectedValue, int actualValue) {
        if (expectedValue != actualValue) {
            logReceivedExchanges();

            fail(message + ". Expected: <" + expectedValue + "> but was: <" + actualValue + ">");
        }
    }

    protected void assertEquals(String message, Object expectedValue, Object actualValue) {
        if (!ObjectHelper.equal(expectedValue, actualValue)) {
            logReceivedExchanges();

            fail(message + ". Expected: <" + expectedValue + "> but was: <" + actualValue + ">");
        }
    }

    private void logReceivedExchanges() {
        for (Exchange exchange : receivedExchanges) {
            LOG.warn("Received exchange: {}", exchange);
            final Message exchangeMessage = exchange.getMessage();
            if (exchangeMessage != null) {
                LOG.warn("Received exchange message: {}", exchangeMessage);
                final Object body = exchangeMessage.getBody();
                if (body != null) {
                    LOG.warn("Received exchange message body: {}", body);
                    LOG.warn("Received exchange message body type: {}", body.getClass());
                }
            }
        }
    }

    /**
     * Asserts that the given {@code predicate} is {@code true}, if not an {@code AssertionError} is raised with the
     * give message.
     *
     * @param message   the message to use in case of a failure.
     * @param predicate the predicate allowing to determinate if it is a failure or not.
     */
    protected void assertTrue(String message, boolean predicate) {
        if (!predicate) {
            fail(message);
        }
    }

    /**
     * Asserts that the given {@code predicate} is {@code false}, if not an {@code AssertionError} is raised with the
     * give message.
     *
     * @param message   the message to use in case of a failure.
     * @param predicate the predicate allowing to determinate if it is a failure or not.
     */
    protected void assertFalse(String message, boolean predicate) {
        if (predicate) {
            fail(message);
        }
    }

    protected void fail(Object message) {
        if (LOG.isDebugEnabled()) {
            List<Exchange> list = getReceivedExchanges();
            int index = 0;
            for (Exchange exchange : list) {
                LOG.debug("{} failed and received[{}]: {}", getEndpointUri(), ++index, exchange);
            }
        }
        if (message instanceof Throwable cause) {
            String msg = "Caught exception on " + getEndpointUri() + " due to: " + cause.getMessage();
            throw new AssertionError(msg, cause);
        } else {
            throw new AssertionError(getEndpointUri() + " " + message);
        }
    }

    public int getExpectedMinimumCount() {
        return expectedMinimumCount;
    }

    public void await() throws InterruptedException {
        if (latch != null) {
            latch.await();
        }
    }

    public boolean await(long timeout, TimeUnit unit) throws InterruptedException {
        if (latch != null) {
            return latch.await(timeout, unit);
        }
        return true;
    }

    @Override
    public boolean isLenientProperties() {
        return true;
    }

    private Exchange getReceivedExchange(int index) {
        if (index <= receivedExchanges.size() - 1) {
            return receivedExchanges.get(index);
        } else {
            fail("There is no exchange at index " + index);

            return null;
        }
    }

    private class MockAssertionTask implements AssertionTask {
        @Override
        public void assertOnIndex(int i) {
            final Exchange exchange = getReceivedExchange(i);

            for (Map.Entry<String, Object> entry : expectedHeaderValues.entrySet()) {
                String key = entry.getKey();
                Object expectedValue = entry.getValue();

                // we accept that an expectedValue of null also means that the header may be absent
                if (expectedValue != null) {
                    assertTrue("Exchange " + i + " has no headers", exchange.getIn().hasHeaders());
                    boolean hasKey = exchange.getIn().getHeaders().containsKey(key);
                    assertTrue("No header with name " + key + " found for message: " + i, hasKey);
                }

                Object actualValue = exchange.getIn().getHeader(key);
                actualValue = extractActualValue(exchange, actualValue, expectedValue);

                assertEquals("Header with name " + key + " for message: " + i, expectedValue, actualValue);
            }
        }

        public void run() {
            for (int i = 0; i < getReceivedExchanges().size(); i++) {
                assertOnIndex(i);
            }
        }
    }
}
