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
package org.apache.pdfbox.pdmodel.graphics.color;

import static org.junit.Assert.assertEquals;

import java.io.IOException;

import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSInteger;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSObject;
import org.junit.Test;

public class PDTristimulusTest
{
    private static final COSName X = COSName.getPDFName("X");

    @Test
    public void testMissingAndInvalidValuesAreZero() throws IOException
    {
        assertValues(new PDTristimulus(array()), 0, 0, 0);
        assertValues(new PDTristimulus(array(COSInteger.ONE)), 1, 0, 0);
        assertValues(new PDTristimulus(array(X, COSInteger.ONE, COSInteger.TWO)), 0, 1, 2);
    }

    @Test
    public void testIndirectValues() throws IOException
    {
        COSArray array = array(new COSObject(COSInteger.ONE), COSInteger.TWO, COSInteger.THREE);
        assertValues(new PDTristimulus(array), 1, 2, 3);
    }

    @Test
    public void testInvalidWhitepointUsesDefault() throws IOException
    {
        COSArray[] invalid = { array(), array(COSInteger.ONE, COSInteger.ONE),
                array(X, COSInteger.ONE, COSInteger.ONE) };
        COSName[] types = { COSName.CALGRAY, COSName.CALRGB, COSName.LAB };
        for (COSName type : types)
        {
            for (COSArray values : invalid)
            {
                assertValues(create(type, COSName.WHITE_POINT, values).getWhitepoint(), 1, 1, 1);
            }
        }
    }

    @Test
    public void testInvalidBlackPointUsesDefault() throws IOException
    {
        PDCIEDictionaryBasedColorSpace colorSpace = create(COSName.CALGRAY,
                COSName.BLACK_POINT, array(X, COSInteger.ONE, COSInteger.ONE));
        assertValues(colorSpace.getBlackPoint(), 0, 0, 0);
    }

    @Test
    public void testValidWhitepointIsKept() throws IOException
    {
        PDCIEDictionaryBasedColorSpace colorSpace = create(COSName.CALGRAY,
                COSName.WHITE_POINT, array(COSInteger.ONE, COSInteger.TWO, COSInteger.THREE));
        assertValues(colorSpace.getWhitepoint(), 1, 2, 3);
    }

    @Test
    public void testToString()
    {
        PDTristimulus tristimulus = new PDTristimulus(array(COSInteger.ONE, X));
        assertEquals("PDTristimulus{1.0, 0.0, 0.0}", tristimulus.toString());
    }

    private static PDCIEDictionaryBasedColorSpace create(COSName type, COSName key, COSArray value)
            throws IOException
    {
        COSDictionary dictionary = new COSDictionary();
        dictionary.setItem(key, value);
        return (PDCIEDictionaryBasedColorSpace) PDColorSpace.create(array(type, dictionary));
    }

    private static void assertValues(PDTristimulus tristimulus, float x, float y, float z)
    {
        assertEquals(x, tristimulus.getX(), 0);
        assertEquals(y, tristimulus.getY(), 0);
        assertEquals(z, tristimulus.getZ(), 0);
    }

    private static COSArray array(COSBase... elements)
    {
        COSArray array = new COSArray();
        for (COSBase element : elements)
        {
            array.add(element);
        }
        return array;
    }
}
