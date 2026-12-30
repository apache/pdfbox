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
package org.apache.pdfbox.pdmodel.common.function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * Tests the {@link PDFunctionType4} class.
 */
class TestPDFunctionType4
{

    private PDFunctionType4 createFunction(String function, float[] domain, float[] range)
            throws IOException
    {
        COSStream stream = new COSStream();
        stream.setInt("FunctionType", 4);
        COSArray domainArray = new COSArray();
        domainArray.setFloatArray(domain);
        stream.setItem("Domain", domainArray);
        COSArray rangeArray = new COSArray();
        rangeArray.setFloatArray(range);
        stream.setItem("Range", rangeArray);
        
        try (OutputStream out = stream.createOutputStream())
        {
            byte[] data = function.getBytes(StandardCharsets.US_ASCII);
            out.write(data, 0, data.length);
        }

        return new PDFunctionType4(stream);
    }

    /**
     * Checks the {@link PDFunctionType4}.
     * @throws Exception if an error occurs
     */
    @Test
    void testFunctionSimple() throws Exception
    {
        String functionText = "{ add }";
        //Simply adds the two arguments and returns the result

        PDFunctionType4 function = createFunction(functionText,
                new float[] {-1.0f, 1.0f, -1.0f, 1.0f},
                new float[] {-1.0f, 1.0f});

        float[] input = new float[] {0.8f, 0.1f};
        float[] output = function.eval(input);

        assertEquals(1, output.length);
        assertEquals(0.9f, output[0], 0.0001f);

        input = new float[] {0.8f, 0.3f}; //results in 1.1f being outside Range
        output = function.eval(input);

        assertEquals(1, output.length);
        assertEquals(1f, output[0]);

        input = new float[] {0.8f, 1.2f}; //input argument outside Dimension
        output = function.eval(input);

        assertEquals(1, output.length);
        assertEquals(1f, output[0]);
    }

    /**
     * Checks the handling of the argument order for a {@link PDFunctionType4}.
     * @throws Exception if an error occurs
     */
    @Test
    void testFunctionArgumentOrder() throws Exception
    {
        String functionText = "{ pop }";
        // pops an argument (2nd) and returns the next argument (1st)

        PDFunctionType4 function = createFunction(functionText,
                new float[] {-1.0f, 1.0f, -1.0f, 1.0f},
                new float[] {-1.0f, 1.0f});

        float[] input = new float[] {-0.7f, 0.0f };
        float[] output = function.eval(input);

        assertEquals(1, output.length);
        assertEquals(-0.7f, output[0], 0.0001f);
    }

    /**
     * Each "copy" doubles the stack, so that a short function would build a huge stack.
     */
    @Test
    void testCopyChain() throws IOException
    {
        StringBuilder functionText = new StringBuilder("{ 1");
        for (int i = 0; i < 20; i++)
        {
            functionText.append(' ').append(1 << i).append(" copy");
        }
        functionText.append(" }");
        PDFunctionType4 function = createFunction(functionText.toString(),
                new float[] { 0, 1 }, new float[] { 0, 1 });

        assertThrows(IOException.class, () -> function.eval(new float[] { 0.5f }));
    }

    /**
     * A procedure that leaves a copy of itself on the stack is executed again and again.
     */
    @Test
    void testSelfDuplicatingProcedure() throws IOException
    {
        PDFunctionType4 function = createFunction("{ { dup } dup }",
                new float[] { 0, 1 }, new float[] { 0, 1 });

        assertThrows(IOException.class, () -> function.eval(new float[] { 0.5f }));
    }

    /**
     * A procedure on the stack that calls itself twice for each level, 2^30 calls in total.
     */
    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void testProcedureTree() throws IOException
    {
        // stack before each call: procedure, level
        String procedure = "{ dup 0 gt { 1 sub 2 copy 1 index true exch if "
                + "1 index true exch if } { pop pop } ifelse }";
        PDFunctionType4 function = createFunction("{ " + procedure + " 30 1 index true exch if }",
                new float[] { 0, 1 }, new float[] { 0, 1 });

        assertThrows(IOException.class, () -> function.eval(new float[] { 0.5f }));
    }

    /**
     * PDFBOX-6321: an invalid function must result in an IOException.
     *
     * @throws IOException if the function can't be created
     */
    @Test
    void testInvalidFunction() throws IOException
    {
        String[] functions = { "{ pop true }", "{ 5 index }", "{ -1 index }", "{ 1 0 mod }",
                "{ foo }", "{ add }", "{ 5 copy }" };
        for (String text : functions)
        {
            PDFunctionType4 function = createFunction(text, new float[] { 0, 1 },
                    new float[] { 0, 1 });
            assertThrows(IOException.class, () -> function.eval(new float[] {1}), text);
        }
    }
}
