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

import java.awt.BasicStroke;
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
import static org.junit.jupiter.api.Assertions.assertTrue;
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
            // blue image with a thick yellow diagonal cross
            BufferedImage bim = new BufferedImage(1000, 1000, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = bim.createGraphics();
            g.setColor(Color.BLUE);
            g.fillRect(0, 0, 1000, 1000);
            g.setColor(Color.YELLOW);
            g.setStroke(new BasicStroke(100));
            g.drawLine(0, 0, 999, 999);
            g.drawLine(0, 999, 999, 0);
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

            // default implementation: the downscaled cross is drawn; the image is at
            // x = 100..199 and y = 792 - 150 = 642..691
            PDFRenderer defaultRenderer = new PDFRenderer(doc);
            BufferedImage defaultImage = defaultRenderer.renderImage(0);
            // center of the cross
            assertColorNear(Color.YELLOW, defaultImage.getRGB(150, 667));
            // left and right middle, away from the cross
            assertColorNear(Color.BLUE, defaultImage.getRGB(105, 667));
            assertColorNear(Color.BLUE, defaultImage.getRGB(194, 667));

            List<String> calls = new ArrayList<>();
            List<Integer> receivedPixels = new ArrayList<>();
            PDFRenderer renderer = new PDFRenderer(doc)
            {
                @Override
                protected Image getScaledImage(PDImage pdImage, BufferedImage image, int width,
                        int height)
                {
                    calls.add(image.getWidth() + "x" + image.getHeight() + "->" + width + "x" +
                            height);
                    receivedPixels.add(image.getRGB(500, 500));
                    receivedPixels.add(image.getRGB(50, 500));
                    BufferedImage scaled =
                            new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
                    Graphics2D g2 = scaled.createGraphics();
                    g2.setColor(Color.RED);
                    g2.fillRect(0, 0, width, height);
                    g2.dispose();
                    return scaled;
                }
            };
            for (int i = 0; i < doc.getNumberOfPages(); i++)
            {
                BufferedImage image = renderer.renderImage(i);
                // the image returned by the overriding method is drawn
                assertEquals(Color.RED.getRGB(), image.getRGB(150, 667));
                // outside of the image nothing changes
                assertEquals(Color.WHITE.getRGB(), image.getRGB(50, 50));
            }
            assertEquals(Arrays.asList("1000x1000->100x50", "1000x1000->100x50",
                    "1000x1000->100x50"), calls);
            // the overriding method gets the image with the cross: yellow in the center, blue
            // in the left middle
            for (int i = 0; i < receivedPixels.size(); i += 2)
            {
                assertEquals(Color.YELLOW.getRGB(), (int) receivedPixels.get(i));
                assertEquals(Color.BLUE.getRGB(), (int) receivedPixels.get(i + 1));
            }
        }
    }

    private static void assertColorNear(Color expected, int rgb)
    {
        Color actual = new Color(rgb);
        int diff = Math.max(Math.abs(expected.getRed() - actual.getRed()),
                Math.max(Math.abs(expected.getGreen() - actual.getGreen()),
                        Math.abs(expected.getBlue() - actual.getBlue())));
        assertTrue(diff <= 32, "expected " + expected + " but was " + actual);
    }
}
