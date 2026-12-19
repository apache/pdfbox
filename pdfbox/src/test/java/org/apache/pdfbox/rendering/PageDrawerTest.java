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

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.graphics.color.PDColor;
import org.apache.pdfbox.pdmodel.graphics.color.PDColorSpace;
import org.apache.pdfbox.pdmodel.graphics.color.PDPattern;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImage;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.pdmodel.graphics.pattern.PDShadingPattern;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import org.junit.jupiter.api.Test;

class PageDrawerTest
{
    /**
     * PDFBOX-6420
     *
     * @throws IOException 
     */
    @Test
    void testNullShading() throws IOException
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

    /**
     * Test that the downscaling of an image that is drawn much smaller than its size can be
     * replaced by overriding {@link PDFRenderer#getScaledImage(PDImage, BufferedImage, int, int)}.
     *
     * @throws IOException
     */
    @Test
    void testGetScaledImageOverride() throws IOException
    {
        try (PDDocument doc = new PDDocument())
        {
            BufferedImage bim = new BufferedImage(1000, 1000, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = bim.createGraphics();
            g.setColor(Color.BLUE);
            g.fillRect(0, 0, 1000, 1000);
            g.dispose();
            PDImageXObject img = LosslessFactory.createFromImage(doc, bim);
            for (int i = 0; i < 3; i++)
            {
                PDPage page = new PDPage();
                doc.addPage(page);
                try (PDPageContentStream cs = new PDPageContentStream(doc, page))
                {
                    cs.drawImage(img, 100, 100, 100, 50);
                }
            }

            // default implementation: the downscaled image is drawn
            PDFRenderer defaultRenderer = new PDFRenderer(doc);
            BufferedImage defaultImage = defaultRenderer.renderImage(0);
            assertEquals(Color.BLUE.getRGB(), defaultImage.getRGB(150, 792 - 125));

            // the overriding method returns a white image with a red diagonal cross
            BufferedImage cross = new BufferedImage(100, 50, BufferedImage.TYPE_INT_RGB);
            Graphics2D g2 = cross.createGraphics();
            g2.setColor(Color.WHITE);
            g2.fillRect(0, 0, 100, 50);
            g2.setColor(Color.RED);
            g2.drawLine(0, 0, 99, 49);
            g2.drawLine(0, 49, 99, 0);
            g2.dispose();

            List<String> calls = new ArrayList<>();
            PDFRenderer renderer = new PDFRenderer(doc)
            {
                @Override
                protected Image getScaledImage(PDImage pdImage, BufferedImage image, int width,
                        int height)
                {
                    calls.add(image.getWidth() + "x" + image.getHeight() + "->" + width + "x" +
                            height);
                    return cross;
                }
            };
            for (int i = 0; i < doc.getNumberOfPages(); i++)
            {
                BufferedImage image = renderer.renderImage(i);
                // the image returned by the overriding method is drawn at the image position,
                // pixel by pixel; the image is at x = 100..199 and y = 792 - 150 = 642..691
                for (int y = 0; y < 50; y++)
                {
                    for (int x = 0; x < 100; x++)
                    {
                        assertEquals(cross.getRGB(x, y), image.getRGB(100 + x, 642 + y),
                                "page " + i + ", x " + x + ", y " + y);
                    }
                }
                // outside of the image nothing changes
                assertEquals(Color.WHITE.getRGB(), image.getRGB(50, 50));
            }
            assertEquals(Arrays.asList("1000x1000->100x50", "1000x1000->100x50",
                    "1000x1000->100x50"), calls);
        }
    }
}
