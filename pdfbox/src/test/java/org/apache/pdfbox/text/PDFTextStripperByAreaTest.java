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

package org.apache.pdfbox.text;

import java.awt.geom.Rectangle2D;
import java.io.File;
import java.io.IOException;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.documentinterchange.markedcontent.PDPropertyList;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.util.Matrix;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 *
 * @author Tilman Hausherr
 */
class PDFTextStripperByAreaTest
{
    @Test
    void testSomeMethod() throws IOException
    {
        File pdfFile = new File("src/test/resources/input","eu-001.pdf");
        try (PDDocument doc = Loader.loadPDF(pdfFile))
        {
            String regionName = "region";
            PDFTextStripperByArea textAreaStripper = new PDFTextStripperByArea();
            textAreaStripper.setShouldSeparateByBeads(false); // does nothing
            textAreaStripper.setSortByPosition(true);
            Rectangle2D rect = new Rectangle2D.Double(65, 227, 472, 34);
            textAreaStripper.addRegion(regionName, rect);
            textAreaStripper.setLineSeparator("");
            textAreaStripper.extractRegions(doc.getPage(0));
            String textForRegion = textAreaStripper.getTextForRegion(regionName);
            textForRegion = textForRegion.trim();
            Assertions.assertEquals("In the following tables you will find the 91 E-PRTR "
                    + "pollutants and their thresholds broken down by the 7 groups used in all "
                    + "the searches of the E-PRTR website.", textForRegion);
            textAreaStripper.removeRegion(regionName);
            rect = new Rectangle2D.Double(230, 370, 369, 10);
            textAreaStripper.addRegion(regionName, rect);
            textAreaStripper.extractRegions(doc.getPage(2));
            textForRegion = textAreaStripper.getTextForRegion(regionName);
            textForRegion = textForRegion.trim();
            Assertions.assertEquals("Inorganic substances", textForRegion);
            Assertions.assertEquals(1, textAreaStripper.getRegions().size());
        }
    }
    @Test
    void testSharedTextInOverlappingRegions() throws IOException
    {
        try (PDDocument doc = new PDDocument())
        {
            PDFTextStripperByArea stripper = createOverlappingRegionsStripper();
            stripper.setSuppressDuplicateOverlappingText(true);
            assertRegionText(stripper, addPageWithText(doc, 1), "A");
        }
    }

    @Test
    void testDuplicateTextInOverlappingRegions() throws IOException
    {
        try (PDDocument doc = new PDDocument())
        {
            PDPage firstPage = addPageWithText(doc, 2);
            PDPage secondPage = addPageWithText(doc, 2);
            PDFTextStripperByArea stripper = createOverlappingRegionsStripper();

            stripper.setSuppressDuplicateOverlappingText(false);
            assertRegionText(stripper, firstPage, "AA");
            stripper.setSuppressDuplicateOverlappingText(true);
            assertRegionText(stripper, firstPage, "A");
            assertRegionText(stripper, secondPage, "A");
            assertRegionText(stripper, firstPage, "A");
        }
    }

    @Test
    void testDiacriticInOverlappingRegions() throws IOException
    {
        try (PDDocument doc = new PDDocument())
        {
            PDPage page = addPageWithText(doc, 1);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page,
                    PDPageContentStream.AppendMode.APPEND, false, true))
            {
                cs.beginText();
                cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                cs.newLineAtOffset(51, 700);
                cs.showText("\u02C6");
                cs.endText();
            }
            assertRegionText(createOverlappingRegionsStripper(), page, "A\u0302");
        }
    }

    @Test
    void testActualTextInRegion() throws IOException
    {
        try (PDDocument doc = new PDDocument())
        {
            PDPage page = addPageWithText(doc, 1);
            COSDictionary properties = new COSDictionary();
            properties.setString(COSName.ACTUAL_TEXT, "A");
            try (PDPageContentStream cs = new PDPageContentStream(doc, page,
                    PDPageContentStream.AppendMode.APPEND, false, true))
            {
                cs.beginMarkedContent(COSName.SPAN, PDPropertyList.create(properties));
                cs.beginText();
                cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                cs.newLineAtOffset(50, 700);
                cs.showText("B");
                cs.endText();
                cs.endMarkedContent();
            }
            PDFTextStripperByArea stripper = createOverlappingRegionsStripper();
            stripper.removeRegion("outer");
            stripper.extractRegions(page);
            Assertions.assertEquals("AA", stripper.getTextForRegion("inner").trim());
        }
    }

    private static PDFTextStripperByArea createOverlappingRegionsStripper()
    {
        PDFTextStripperByArea stripper = new PDFTextStripperByArea();
        stripper.addRegion("inner", new Rectangle2D.Double(45, 80, 25, 20));
        stripper.addRegion("outer", new Rectangle2D.Double(40, 75, 40, 30));
        return stripper;
    }

    private static void assertRegionText(PDFTextStripperByArea stripper, PDPage page, String expected)
            throws IOException
    {
        stripper.extractRegions(page);
        Assertions.assertEquals(expected, stripper.getTextForRegion("inner").trim(), "inner");
        Assertions.assertEquals(expected, stripper.getTextForRegion("outer").trim(), "outer");
    }

    private static PDPage addPageWithText(PDDocument doc, int draws) throws IOException
    {
        PDPage page = new PDPage();
        doc.addPage(page);
        try (PDPageContentStream cs = new PDPageContentStream(doc, page))
        {
            cs.beginText();
            cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
            for (int i = 0; i < draws; i++)
            {
                cs.setTextMatrix(Matrix.getTranslateInstance(50, 700));
                cs.showText("A");
            }
            cs.endText();
        }
        return page;
    }
}
