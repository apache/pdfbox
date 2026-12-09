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
package org.apache.pdfbox.pdmodel.interactive.form;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;

import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSStream;
import org.apache.pdfbox.cos.COSString;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts.FontName;
import org.apache.pdfbox.pdmodel.graphics.color.PDDeviceRGB;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAppearanceStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class PDDefaultAppearanceStringTest
{
    // Used to check resources lookup 
    private PDResources resources;
    private COSName fontResourceName;
    private PDType1Font helvetica; 
    
    @BeforeEach
    void setUp()
    {
        resources = new PDResources();
        helvetica = new PDType1Font(FontName.HELVETICA);
        // the resource name is created when the font is added so need
        // to capture that
        fontResourceName = resources.add(helvetica);
    }
    
    @Test
    void testParseDAString() throws IOException
    {
        COSString sampleString = new COSString("/" + fontResourceName.getName() + " 12 Tf 0.019 0.305 0.627 rg");

        PDDefaultAppearanceString defaultAppearanceString = new PDDefaultAppearanceString(sampleString, resources);

        assertEquals(12, defaultAppearanceString.getFontSize(), 0.001);
        assertEquals(helvetica, defaultAppearanceString.getFont());
        assertEquals(PDDeviceRGB.INSTANCE, defaultAppearanceString.getFontColor().getColorSpace());
        assertEquals(0.019, defaultAppearanceString.getFontColor().getComponents()[0], 0.0001);
        assertEquals(0.305, defaultAppearanceString.getFontColor().getComponents()[1], 0.0001);
        assertEquals(0.627, defaultAppearanceString.getFontColor().getComponents()[2], 0.0001);
    }
    
    @Test
    void testFontResourceUnavailable()
    {
        COSString sampleString = new COSString("/Helvetica 12 Tf 0.019 0.305 0.627 rg");
        assertThrows(IOException.class, () -> {
            new PDDefaultAppearanceString(sampleString, resources);
        });
    }
    
    @Test
    void testWrongNumberOfColorArguments()
    {
        COSString sampleString = new COSString("/Helvetica 12 Tf 0.305 0.627 rg");
        assertThrows(IOException.class, () -> {
            new PDDefaultAppearanceString(sampleString, resources);
        });
    }

    /**
     * PDFBOX-6404: a font missing from the appearance stream resources is copied from /DR.
     */
    @Test
    void testCopyNeededResourcesAddsMissingFont() throws IOException
    {
        PDDefaultAppearanceString defaultAppearanceString = new PDDefaultAppearanceString(
                new COSString("/" + fontResourceName.getName() + " 12 Tf"), resources);
        PDAppearanceStream appearanceStream = new PDAppearanceStream(new COSStream());

        defaultAppearanceString.copyNeededResourcesTo(appearanceStream);

        assertSame(helvetica.getCOSObject(), getStreamFont(appearanceStream));
    }

    /**
     * PDFBOX-6404: an existing font entry with the same name is left intact (ISO 32000-2,
     * 12.7.4.3) and is not loaded as PDFont. The entry is a Type0 font without descendant fonts,
     * so loading it would throw an IOException.
     */
    @Test
    void testCopyNeededResourcesKeepsExistingFont() throws IOException
    {
        PDDefaultAppearanceString defaultAppearanceString = new PDDefaultAppearanceString(
                new COSString("/" + fontResourceName.getName() + " 12 Tf"), resources);
        COSDictionary existingFont = new COSDictionary();
        existingFont.setItem(COSName.TYPE, COSName.FONT);
        existingFont.setItem(COSName.SUBTYPE, COSName.TYPE0);
        COSDictionary fonts = new COSDictionary();
        fonts.setItem(fontResourceName, existingFont);
        COSDictionary streamResources = new COSDictionary();
        streamResources.setItem(COSName.FONT, fonts);
        PDAppearanceStream appearanceStream = new PDAppearanceStream(new COSStream());
        appearanceStream.setResources(new PDResources(streamResources));

        defaultAppearanceString.copyNeededResourcesTo(appearanceStream);

        assertSame(existingFont, getStreamFont(appearanceStream));
    }

    private COSBase getStreamFont(PDAppearanceStream appearanceStream)
    {
        return appearanceStream.getResources().getCOSObject().getCOSDictionary(COSName.FONT)
                .getDictionaryObject(fontResourceName);
    }
}
