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
package org.apache.camel.component.jt400;

import java.util.List;

import com.ibm.as400.access.AS400;
import com.ibm.as400.access.ProgramParameter;
import org.apache.camel.Exchange;
import org.apache.camel.InvalidPayloadException;
import org.apache.camel.support.DefaultExchange;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Builds the program parameter list of {@link Jt400PgmProducer} without connecting to an IBM i system.
 */
public class Jt400PgmProducerTest extends Jt400TestSupport {

    private static final String PGM_URI = "jt400://USER:password@host/qsys.lib/library.lib/prog.pgm"
                                          + "?connectionPool=#mockPool&fieldsLength=4,8";
    private static final String PGM_URI_NO_LENGTH = "jt400://USER:password@host/qsys.lib/library.lib/prog.pgm"
                                                    + "?connectionPool=#mockPool";

    private static final String SRVPGM_URI = "jt400://USER:password@host/qsys.lib/library.lib/srvpgm.srvpgm"
                                             + "?connectionPool=#mockPool&procedureName=proc";

    private final AS400 iSeries = new AS400("host", "USER", "password".toCharArray());

    @Test
    public void testNoOutputFieldsIdxMeansInputOnly() throws Exception {
        Jt400Endpoint endpoint = context.getEndpoint(PGM_URI, Jt400Endpoint.class);
        assertNull(endpoint.getOutputFieldsIdxArray());
        assertFalse(endpoint.isFieldIdxForOuput(0));

        ProgramParameter[] parameters = createParameterList(endpoint, new Object[] { 1, 2L });

        assertEquals(2, parameters.length);
        assertArrayEquals(new byte[] { 0, 0, 0, 1 }, parameters[0].getInputData());
        assertEquals(0, parameters[0].getOutputDataLength());
        assertArrayEquals(new byte[] { 0, 0, 0, 0, 0, 0, 0, 2 }, parameters[1].getInputData());
        assertEquals(0, parameters[1].getOutputDataLength());
    }

    @Test
    public void testListBody() throws Exception {
        Jt400Endpoint endpoint = context.getEndpoint(PGM_URI + "&outputFieldsIdx=1", Jt400Endpoint.class);

        ProgramParameter[] parameters = createParameterList(endpoint, List.of(1, new byte[0]));

        assertEquals(2, parameters.length);
        assertArrayEquals(new byte[] { 0, 0, 0, 1 }, parameters[0].getInputData());
        assertEquals(0, parameters[0].getOutputDataLength());
        assertEquals(8, parameters[1].getOutputDataLength());
    }

    @Test
    public void testOutputFieldsIdxInAnyOrder() throws Exception {
        Jt400Endpoint endpoint = context.getEndpoint(PGM_URI + ",16&outputFieldsIdx=2,0", Jt400Endpoint.class);
        assertTrue(endpoint.isFieldIdxForOuput(0));
        assertFalse(endpoint.isFieldIdxForOuput(1));
        assertTrue(endpoint.isFieldIdxForOuput(2));

        ProgramParameter[] parameters = createParameterList(endpoint, new Object[] { null, 1, null });

        assertEquals(4, parameters[0].getOutputDataLength());
        assertEquals(0, parameters[1].getOutputDataLength());
        assertEquals(16, parameters[2].getOutputDataLength());
    }

    @Test
    public void testNoFieldsLengthForNumbers() throws Exception {
        Jt400Endpoint endpoint = context.getEndpoint(PGM_URI_NO_LENGTH, Jt400Endpoint.class);

        ProgramParameter[] parameters = createParameterList(endpoint, new Object[] { 1, 2L });

        assertEquals(2, parameters.length);
        assertArrayEquals(new byte[] { 0, 0, 0, 1 }, parameters[0].getInputData());
        assertArrayEquals(new byte[] { 0, 0, 0, 0, 0, 0, 0, 2 }, parameters[1].getInputData());
    }

    @Test
    public void testNoFieldsLengthForOutputField() {
        Jt400Endpoint endpoint = context.getEndpoint(PGM_URI_NO_LENGTH + "&outputFieldsIdx=0", Jt400Endpoint.class);

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> createParameterList(endpoint, new Object[] { null }));
        assertTrue(e.getMessage().contains("fieldsLength"), e.getMessage());
    }

    @Test
    public void testFieldsLengthTooShort() {
        Jt400Endpoint endpoint = context.getEndpoint(PGM_URI + "&outputFieldsIdx=2", Jt400Endpoint.class);

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> createParameterList(endpoint, new Object[] { 1, 2L, null }));
        assertTrue(e.getMessage().contains("fieldsLength"), e.getMessage());
    }

    @Test
    public void testServiceProgramParametersPassedByValueOnlyUpTo4Bytes() throws Exception {
        Jt400Endpoint endpoint = context.getEndpoint(SRVPGM_URI + "&fieldsLength=4,8,4,10,2,10,6&outputFieldsIdx=5,6",
                Jt400Endpoint.class);

        ProgramParameter[] parameters = createParameterList(endpoint,
                new Object[] { 1, 2L, "ABCD", "ABCDEFGHIJ", new byte[] { 1, 2 }, null, "IN" });

        // input-only: by value when it fits in 4 bytes, otherwise by reference
        assertEquals(ProgramParameter.PASS_BY_VALUE, parameters[0].getParameterType());
        assertEquals(ProgramParameter.PASS_BY_REFERENCE, parameters[1].getParameterType());
        assertArrayEquals(new byte[] { 0, 0, 0, 0, 0, 0, 0, 2 }, parameters[1].getInputData());
        assertEquals(ProgramParameter.PASS_BY_VALUE, parameters[2].getParameterType());
        assertEquals(ProgramParameter.PASS_BY_REFERENCE, parameters[3].getParameterType());
        assertEquals(10, parameters[3].getInputData().length);
        assertEquals(ProgramParameter.PASS_BY_VALUE, parameters[4].getParameterType());
        // output-only and input-output: always by reference
        assertEquals(ProgramParameter.PASS_BY_REFERENCE, parameters[5].getParameterType());
        assertEquals(10, parameters[5].getOutputDataLength());
        assertEquals(ProgramParameter.PASS_BY_REFERENCE, parameters[6].getParameterType());
        assertEquals(6, parameters[6].getOutputDataLength());
    }

    @Test
    public void testServiceProgramMoreThan7ParametersAllPassedByReference() throws Exception {
        Jt400Endpoint endpoint = context.getEndpoint(SRVPGM_URI + "&fieldsLength=4,4,4,4,4,4,4,10&outputFieldsIdx=7",
                Jt400Endpoint.class);

        ProgramParameter[] parameters = createParameterList(endpoint,
                new Object[] { 1, 2, 3, 4, "ABCD", new byte[] { 1, 2 }, 7, null });

        // more than 7 parameters: all by reference, also the input-only parameters of at most 4 bytes
        assertEquals(8, parameters.length);
        for (int i = 0; i < 7; i++) {
            assertEquals(ProgramParameter.PASS_BY_REFERENCE, parameters[i].getParameterType(), "parameter " + i);
        }
        assertArrayEquals(new byte[] { 0, 0, 0, 1 }, parameters[0].getInputData());
        assertArrayEquals(new byte[] { 1, 2, 0, 0 }, parameters[5].getInputData());
        assertEquals(ProgramParameter.PASS_BY_REFERENCE, parameters[7].getParameterType());
        assertEquals(10, parameters[7].getOutputDataLength());
    }

    @Test
    public void testServiceProgram7ParametersSmallInputsByValue() throws Exception {
        Jt400Endpoint endpoint = context.getEndpoint(SRVPGM_URI + "&fieldsLength=4,4,4,4,4,4,10&outputFieldsIdx=6",
                Jt400Endpoint.class);

        ProgramParameter[] parameters = createParameterList(endpoint, new Object[] { 1, 2, 3, 4, 5, 6, null });

        // at most 7 parameters: an input-only parameter of at most 4 bytes stays by value
        for (int i = 0; i < 6; i++) {
            assertEquals(ProgramParameter.PASS_BY_VALUE, parameters[i].getParameterType(), "parameter " + i);
        }
        assertEquals(ProgramParameter.PASS_BY_REFERENCE, parameters[6].getParameterType());
    }

    @Test
    public void testProgramMoreThan7ParametersTypeUnchanged() throws Exception {
        Jt400Endpoint endpoint = context.getEndpoint(PGM_URI_NO_LENGTH + "&fieldsLength=4,4,4,4,4,4,4,4",
                Jt400Endpoint.class);

        ProgramParameter[] parameters = createParameterList(endpoint, new Object[] { 1, 2, 3, 4, 5, 6, 7, 8 });

        // unchanged for a program (*PGM) call
        for (ProgramParameter parameter : parameters) {
            assertEquals(ProgramParameter.PASS_BY_VALUE, parameter.getParameterType());
        }
    }

    @Test
    public void testProgramParameterTypeUnchanged() throws Exception {
        Jt400Endpoint endpoint = context.getEndpoint(PGM_URI + ",10&outputFieldsIdx=2", Jt400Endpoint.class);

        ProgramParameter[] parameters = createParameterList(endpoint, new Object[] { 1, "ABCDEFGH", null });

        // unchanged for a program (*PGM) call, which does not use the parameter type
        assertEquals(ProgramParameter.PASS_BY_VALUE, parameters[0].getParameterType());
        assertEquals(ProgramParameter.PASS_BY_VALUE, parameters[1].getParameterType());
        assertEquals(ProgramParameter.PASS_BY_VALUE, parameters[2].getParameterType());
    }

    @Test
    public void testInvalidBody() {
        Jt400Endpoint endpoint = context.getEndpoint(PGM_URI, Jt400Endpoint.class);

        assertThrows(InvalidPayloadException.class, () -> createParameterList(endpoint, new Object()));
    }

    private ProgramParameter[] createParameterList(Jt400Endpoint endpoint, Object body) throws Exception {
        Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setBody(body);
        return new Jt400PgmProducer(endpoint).getParameterList(exchange, iSeries);
    }

}
