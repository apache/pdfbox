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
package org.apache.pdfbox.cos;

import org.apache.pdfbox.pdmodel.common.PDRectangle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import org.junit.jupiter.api.Test;

class COSDictionaryTest
{
    @Test
    void testCOSDictionaryNotEqualsCOSStream()
    {
        COSDictionary cosDictionary = new COSDictionary();
        COSStream cosStream = new COSStream();
        cosDictionary.setItem(COSName.BE, COSName.BE);
        cosDictionary.setInt(COSName.LENGTH, 0);
        cosStream.setItem(COSName.BE, COSName.BE);
        assertNotEquals(cosDictionary, cosStream,
                "a COSDictionary shall not be equal to a COSStream with the same dictionary entries");
        assertNotEquals(cosStream, cosDictionary,
                "a COSStream shall not be equal to a COSDictionary with the same dictionary entries");
    }

    @Test
    void testGetObjectFromPath()
    {
        COSArray annots = new COSArray();
        COSDictionary dict1 = new COSDictionary();
        dict1.setItem(COSName.RECT, new PDRectangle(1, 2));
        annots.add(dict1);
        COSDictionary dict2 = new COSDictionary();
        dict2.setItem(COSName.ANNOTS, annots);
        COSBase base = dict2.getObjectFromPath("Annots/[0]/Rect");
        PDRectangle rect = new PDRectangle((COSArray) base);
        assertEquals(1, rect.getWidth());
        assertEquals(2, rect.getHeight());
    }
}
