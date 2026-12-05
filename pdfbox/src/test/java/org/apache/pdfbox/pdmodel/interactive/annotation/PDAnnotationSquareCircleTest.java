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
package org.apache.pdfbox.pdmodel.interactive.annotation;

import static org.junit.Assert.assertTrue;

import java.io.IOException;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.junit.Test;

public class PDAnnotationSquareCircleTest
{
    /**
     * A cloudy square that would need about 160000 curls gets a plain border.
     */
    @Test
    public void createHugeCloudySquare() throws IOException
    {
        assertTrue(getHugeCloudyAppearanceLength(PDAnnotationSquareCircle.SUB_TYPE_SQUARE) < 10000);
    }

    /**
     * A cloudy circle that would need about 100000 curls gets a plain border.
     */
    @Test
    public void createHugeCloudyCircle() throws IOException
    {
        assertTrue(getHugeCloudyAppearanceLength(PDAnnotationSquareCircle.SUB_TYPE_CIRCLE) < 10000);
    }

    private static long getHugeCloudyAppearanceLength(String subType) throws IOException
    {
        PDDocument document = new PDDocument();
        try
        {
            PDBorderEffectDictionary borderEffect = new PDBorderEffectDictionary();
            borderEffect.setStyle(PDBorderEffectDictionary.STYLE_CLOUDY);
            borderEffect.setIntensity(1);
            PDAnnotationSquareCircle annotation = new PDAnnotationSquareCircle(subType);
            annotation.setRectangle(new PDRectangle(0, 0, 300000, 300000));
            annotation.setBorderEffect(borderEffect);

            annotation.constructAppearances(document);

            return annotation.getNormalAppearanceStream().getCOSObject().getLength();
        }
        finally
        {
            document.close();
        }
    }
}
