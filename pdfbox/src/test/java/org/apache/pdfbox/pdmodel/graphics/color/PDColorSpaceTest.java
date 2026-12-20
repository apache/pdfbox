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
import static org.junit.Assert.assertSame;
import static org.junit.Assert.fail;

import java.io.IOException;

import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSInteger;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSString;
import org.apache.pdfbox.pdmodel.PDResources;

import org.junit.Test;

/**
 * 
 * @author Claude Code Sonnet 5.5
 */
public class PDColorSpaceTest
{
    private static final COSName CS0 = COSName.getPDFName("CS0");
    private static final COSName CS1 = COSName.getPDFName("CS1");

    @Test
    public void testDeviceNTooShort()
    {
        assertCreateFails(array(COSName.DEVICEN), null);
    }

    @Test
    public void testSelfReferencingName()
    {
        assertCreateFails(CS0, resources(CS0, CS0));
    }

    @Test
    public void testNamesReferencingEachOther()
    {
        PDResources resources = resources(CS0, CS1, CS1, CS0);
        assertCreateFails(CS0, resources);
        // a second attempt must fail the same way
        assertCreateFails(CS0, resources);
    }

    @Test
    public void testRecursionThroughArray()
    {
        COSArray indexed = array(COSName.INDEXED, CS0, COSInteger.ZERO, new COSString("abc"));
        assertCreateFails(CS0, resources(CS0, indexed));
    }

    @Test
    public void testDefaultColorSpaceReferringBackToDevice() throws IOException
    {
        PDResources resources = resources(COSName.DEFAULT_RGB, CS0, CS0, COSName.DEVICERGB);
        assertSame(PDDeviceRGB.INSTANCE, PDColorSpace.create(COSName.DEVICERGB, resources));
    }

    @Test
    public void testDefaultColorSpaceUsedByName() throws IOException
    {
        PDResources resources = resources(COSName.DEFAULT_RGB, COSName.DEVICERGB);
        assertSame(PDDeviceRGB.INSTANCE, PDColorSpace.create(COSName.DEFAULT_RGB, resources));
    }

    @Test
    public void testDefaultColorSpaceWithDeviceBase() throws IOException
    {
        // a DeviceN default whose alternate color space is DeviceRGB, used for DeviceRGB itself
        COSDictionary function = new COSDictionary();
        function.setInt(COSName.FUNCTION_TYPE, 2);
        function.setItem(COSName.DOMAIN, array(COSInteger.ZERO, COSInteger.ONE));
        function.setItem(COSName.C0, array(COSInteger.ZERO, COSInteger.ZERO, COSInteger.ZERO));
        function.setItem(COSName.C1, array(COSInteger.ONE, COSInteger.ONE, COSInteger.ONE));
        function.setInt(COSName.N, 1);
        COSArray names = array(COSName.getPDFName("A"), COSName.getPDFName("B"),
                COSName.getPDFName("C"));
        COSArray deviceN = array(COSName.DEVICEN, names, COSName.DEVICERGB, function);
        PDResources resources = resources(COSName.DEFAULT_RGB, deviceN);
        assertEquals(COSName.DEVICEN.getName(),
                PDColorSpace.create(COSName.DEVICERGB, resources).getName());
    }

    @Test
    @SuppressWarnings("deprecation")
    public void testDeprecatedMethods() throws IOException
    {
        PDResources resources = resources(COSName.DEFAULT_RGB, COSName.DEVICERGB);
        assertSame(PDDeviceRGB.INSTANCE, PDColorSpace.create(COSName.DEVICERGB, resources, false));
        assertSame(PDDeviceRGB.INSTANCE, PDColorSpace.create(COSName.DEVICERGB, resources, true));
        assertSame(PDDeviceRGB.INSTANCE, resources.getColorSpace(COSName.DEFAULT_RGB, false));
        assertSame(PDDeviceRGB.INSTANCE, resources.getColorSpace(COSName.DEFAULT_RGB, true));
    }

    private static void assertCreateFails(COSBase colorSpace, PDResources resources)
    {
        try
        {
            PDColorSpace.create(colorSpace, resources);
            fail("IOException expected");
        }
        catch (IOException expected)
        {
            // expected
        }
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

    // pairs of resource name and value
    private static PDResources resources(COSBase... entries)
    {
        COSDictionary colorSpaces = new COSDictionary();
        for (int i = 0; i < entries.length; i += 2)
        {
            colorSpaces.setItem((COSName) entries[i], entries[i + 1]);
        }
        COSDictionary dictionary = new COSDictionary();
        dictionary.setItem(COSName.COLORSPACE, colorSpaces);
        return new PDResources(dictionary);
    }

    // End of Claude Code generated code, to check for names that refer to each other (CS0 → CS1 → CS0)

    @Test
    public void testPDFBox3070() throws IOException
    {
        COSDictionary resourcesDict = new COSDictionary();
        COSDictionary colorSpacesDict = new COSDictionary();
        colorSpacesDict.setItem(COSName.DEFAULT_CMYK, COSName.DEVICECMYK);
        resourcesDict.setItem(COSName.COLORSPACE, colorSpacesDict);
        PDResources resources = new PDResources(resourcesDict);
        PDColorSpace colorSpace = resources.getColorSpace(COSName.DEFAULT_CMYK);
        assertSame(PDDeviceCMYK.INSTANCE, colorSpace);
    }
}
