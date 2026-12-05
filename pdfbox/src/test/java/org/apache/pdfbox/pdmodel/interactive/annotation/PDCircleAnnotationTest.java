/*
 * Copyright 2018 The Apache Software Foundation.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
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

import java.io.IOException;

import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.common.PDRectangle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;

/**
 *
 * @author Tilman Hausherr
 */
class PDCircleAnnotationTest
{
    @Test
    void createDefaultCircleAnnotation()
    {
        PDAnnotation annotation = new PDAnnotationCircle();
        assertEquals(COSName.ANNOT, annotation.getCOSObject().getItem(COSName.TYPE));
        assertEquals(PDAnnotationCircle.SUB_TYPE,
                annotation.getCOSObject().getNameAsString(COSName.SUBTYPE));
    }

    /**
     * A cloudy circle that would need about 100000 curls gets a plain border.
     */
    @Test
    void createHugeCloudyCircle() throws IOException
    {
        try (PDDocument document = new PDDocument())
        {
            PDBorderEffectDictionary borderEffect = new PDBorderEffectDictionary();
            borderEffect.setStyle(PDBorderEffectDictionary.STYLE_CLOUDY);
            borderEffect.setIntensity(1);
            PDAnnotationCircle annotation = new PDAnnotationCircle();
            annotation.setRectangle(new PDRectangle(0, 0, 300000, 300000));
            annotation.setBorderEffect(borderEffect);

            annotation.constructAppearances(document);

            long length = annotation.getNormalAppearanceStream().getCOSObject().getLength();
            assertTrue(length < 10000, length + " bytes");
        }
    }
}
