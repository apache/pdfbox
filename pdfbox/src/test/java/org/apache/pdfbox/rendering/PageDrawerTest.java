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
package org.apache.pdfbox.rendering;

import java.io.IOException;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.graphics.color.PDColor;
import org.apache.pdfbox.pdmodel.graphics.color.PDColorSpace;
import org.apache.pdfbox.pdmodel.graphics.color.PDPattern;
import org.apache.pdfbox.pdmodel.graphics.pattern.PDShadingPattern;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import org.junit.jupiter.api.Test;

public class PageDrawerTest
{
    
    public PageDrawerTest()
    {
    }

    /**
     * PDFBOX-6420
     *
     * @throws IOException 
     */
    @Test
    public void testNullShading() throws IOException
    {
        try (PDDocument doc = new PDDocument())
        {
            PDPage page = new PDPage();
            doc.addPage(page);
            PDResources resources = new PDResources();
            page.setResources(resources);
            PDColorSpace patternColorspace = new PDPattern(null);
            PDShadingPattern shadingPattern = new PDShadingPattern();
            try (PDPageContentStream cs = new PDPageContentStream(doc, page))
            {
                COSName patternName = resources.add(shadingPattern);
                PDColor color = new PDColor(patternName, patternColorspace);
                cs.setNonStrokingColor(color);
                cs.addRect(100, 100, 200, 200);
                cs.fill();
            }
            assertDoesNotThrow(() -> new PDFRenderer(doc).renderImage(0));
        }
    }
    
}
