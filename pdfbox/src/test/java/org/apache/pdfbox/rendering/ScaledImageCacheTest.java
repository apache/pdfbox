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

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSFloat;
import org.apache.pdfbox.cos.COSInteger;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSString;
import org.apache.pdfbox.pdmodel.DefaultResourceCache;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.color.PDColorSpace;
import org.apache.pdfbox.pdmodel.graphics.color.PDDeviceRGB;
import org.apache.pdfbox.pdmodel.graphics.image.PDImage;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.pdmodel.graphics.image.PDInlineImage;
import org.apache.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState;
import org.apache.pdfbox.util.Matrix;
import org.junit.jupiter.api.Test;

class ScaledImageCacheTest
{
    private static final float[] DPIS = { 72, 96, 150, 300 };

    @Test
    void testDisabledByDefault() throws IOException
    {
        try (PDDocument doc = new PDDocument())
        {
            PDFRenderer renderer = new PDFRenderer(doc);
            assertFalse(renderer.isScaledImageCacheEnabled());
            assertEquals(null, renderer.getScaledImageCache());
            renderer.setScaledImageCacheEnabled(true);
            assertTrue(renderer.isScaledImageCacheEnabled());
        }
    }

    /**
     * Rendering with the cache must give the same pixels as rendering without it, at several
     * resolutions, when switching resolutions with the same renderer, with rotated pages and
     * transforms, and with a cache so small that entries are evicted.
     */
    @Test
    void testSamePixelsAsUncached() throws IOException
    {
        try (PDDocument doc = createDocument())
        {
            int pages = doc.getNumberOfPages();
            for (float dpi : DPIS)
            {
                PDFRenderer plain = new PDFRenderer(doc);
                PDFRenderer cached = cachedRenderer(doc, -1);
                for (int i = 0; i < pages; i++)
                {
                    assertSamePixels(plain.renderImageWithDPI(i, dpi),
                            cached.renderImageWithDPI(i, dpi), "page " + i + " dpi " + dpi);
                }
            }

            PDFRenderer plain = new PDFRenderer(doc);
            PDFRenderer switching = cachedRenderer(doc, -1);
            PDFRenderer tiny = cachedRenderer(doc, 64 * 1024);
            for (int round = 0; round < 2; round++)
            {
                for (int i = 0; i < pages; i++)
                {
                    float dpi = DPIS[(i + round) % DPIS.length];
                    BufferedImage expected = plain.renderImageWithDPI(i, dpi);
                    assertSamePixels(expected, switching.renderImageWithDPI(i, dpi),
                            "switching page " + i + " dpi " + dpi);
                    assertSamePixels(expected, tiny.renderImageWithDPI(i, dpi),
                            "small cache page " + i + " dpi " + dpi);
                }
            }
        }
    }

    /**
     * A DeviceRGB image is drawn with a different color space on a page whose resources define
     * /DefaultRGB (PDF 32000 8.6.5.6). The cached image from another page must not be used there.
     */
    @Test
    void testPageDefaultColorSpace() throws IOException
    {
        try (PDDocument doc = new PDDocument())
        {
            PDImageXObject image = LosslessFactory.createFromImage(doc, createImage(2000, 300));
            for (int i = 0; i < 3; i++)
            {
                PDPage page = new PDPage(PDRectangle.A4);
                doc.addPage(page);
                try (PDPageContentStream cs = new PDPageContentStream(doc, page))
                {
                    cs.drawImage(image, 0, 2, 595, 89);
                }
                if (i == 1)
                {
                    page.getResources().put(COSName.DEFAULT_RGB, calRgbColorSpace());
                }
            }
            PDFRenderer plain = new PDFRenderer(doc);
            BufferedImage page0 = plain.renderImageWithDPI(0, 96);
            BufferedImage page1 = plain.renderImageWithDPI(1, 96);
            assertNotEquals(Color.WHITE.getRGB(), page1.getRGB(300, page1.getHeight() - 20),
                    "the image must be drawn");
            assertNotEquals(page0.getRGB(300, page0.getHeight() - 20),
                    page1.getRGB(300, page1.getHeight() - 20), "DefaultRGB must change the colors");
            PDFRenderer cached = cachedRenderer(doc, -1);
            for (int i = 0; i < 3; i++)
            {
                assertSamePixels(plain.renderImageWithDPI(i, 96), cached.renderImageWithDPI(i, 96),
                        "DefaultRGB page " + i);
            }
        }
    }

    /**
     * The base of an indexed color space is also replaced by /DefaultRGB, and it can be a name
     * that refers to a color space resource of the page. The cached image from another page must
     * not be used in both cases.
     */
    @Test
    void testIndexedColorSpaceDependingOnPage() throws IOException
    {
        for (boolean named : new boolean[] { false, true })
        {
            try (PDDocument doc = new PDDocument())
            {
                COSName base = named ? COSName.getPDFName("CS0") : COSName.DEVICERGB;
                PDImageXObject image = createIndexedImage(doc, base);
                for (int i = 0; i < 3; i++)
                {
                    PDPage page = new PDPage(PDRectangle.A4);
                    doc.addPage(page);
                    try (PDPageContentStream cs = new PDPageContentStream(doc, page))
                    {
                        cs.drawImage(image, 0, 2, 595, 89);
                    }
                    PDResources resources = page.getResources();
                    if (named)
                    {
                        resources.put(base, i == 1 ? calRgbColorSpace() : PDDeviceRGB.INSTANCE);
                    }
                    else if (i == 1)
                    {
                        resources.put(COSName.DEFAULT_RGB, calRgbColorSpace());
                    }
                }
                PDFRenderer plain = new PDFRenderer(doc);
                BufferedImage page0 = plain.renderImageWithDPI(0, 96);
                BufferedImage page1 = plain.renderImageWithDPI(1, 96);
                assertNotEquals(Color.WHITE.getRGB(), page1.getRGB(300, page1.getHeight() - 20),
                        "the image must be drawn");
                assertNotEquals(page0.getRGB(300, page0.getHeight() - 20),
                        page1.getRGB(300, page1.getHeight() - 20),
                        "the page resources must change the colors, named: " + named);
                PDFRenderer cached = cachedRenderer(doc, -1);
                for (int i = 0; i < 3; i++)
                {
                    assertSamePixels(plain.renderImageWithDPI(i, 96),
                            cached.renderImageWithDPI(i, 96),
                            "indexed page " + i + ", named: " + named);
                }
            }
        }
    }

    /**
     * In a loaded document, the pages share one PDImageXObject instance through the resource cache
     * of the document (see {@link PDResources#getXObject(COSName)}), and its color space is
     * resolved once, with the resources of the page that created the instance. Here the indexed
     * image is first created on page 0, whose /DefaultRGB replaces the DeviceRGB base, and that
     * instance is reused on page 1, which has no /DefaultRGB. After a new resource cache, page 1
     * creates a new instance with a DeviceRGB base. The image cached for page 1 with the first
     * instance must not be used for the second one, because the pixels are different.
     */
    @Test
    void testSharedImageInstanceInLoadedDocument() throws IOException
    {
        byte[] pdf;
        try (PDDocument doc = new PDDocument())
        {
            PDImageXObject image = createIndexedImage(doc, COSName.DEVICERGB);
            for (int i = 0; i < 2; i++)
            {
                PDPage page = new PDPage(PDRectangle.A4);
                doc.addPage(page);
                try (PDPageContentStream cs = new PDPageContentStream(doc, page))
                {
                    cs.drawImage(image, 0, 2, 595, 89);
                }
                if (i == 0)
                {
                    page.getResources().put(COSName.DEFAULT_RGB, calRgbColorSpace());
                }
            }
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            doc.save(baos);
            pdf = baos.toByteArray();
        }
        try (PDDocument doc = Loader.loadPDF(pdf))
        {
            PDFRenderer plain = new PDFRenderer(doc);
            PDFRenderer cached = cachedRenderer(doc, -1);
            for (int i = 0; i < 2; i++)
            {
                assertSamePixels(plain.renderImageWithDPI(i, 96), cached.renderImageWithDPI(i, 96),
                        "shared instance, page " + i);
            }
            BufferedImage sharedPage1 = plain.renderImageWithDPI(1, 96);

            // page 1 now gets its own instance, with the DeviceRGB base
            doc.setResourceCache(new DefaultResourceCache());
            BufferedImage ownPage1 = plain.renderImageWithDPI(1, 96);
            assertNotEquals(Color.WHITE.getRGB(), ownPage1.getRGB(300, ownPage1.getHeight() - 20),
                    "the image must be drawn");
            assertNotEquals(sharedPage1.getRGB(300, sharedPage1.getHeight() - 20),
                    ownPage1.getRGB(300, ownPage1.getHeight() - 20),
                    "the instance created on page 0 must have a different color space");
            assertSamePixels(ownPage1, cached.renderImageWithDPI(1, 96), "own instance, page 1");
        }
    }

    /**
     * A gray gradient as an indexed image with a lookup table that changes the colors, so that the
     * base color space matters.
     */
    private static PDImageXObject createIndexedImage(PDDocument doc, COSName base)
            throws IOException
    {
        BufferedImage gray = new BufferedImage(2000, 300, BufferedImage.TYPE_BYTE_GRAY);
        Graphics2D g = gray.createGraphics();
        g.setPaint(new GradientPaint(0, 0, Color.BLACK, 2000, 300, Color.WHITE));
        g.fillRect(0, 0, 2000, 300);
        g.dispose();
        PDImageXObject image = LosslessFactory.createFromImage(doc, gray);
        byte[] lookup = new byte[256 * 3];
        for (int i = 0; i < 256; i++)
        {
            lookup[i * 3] = (byte) i;
            lookup[i * 3 + 1] = (byte) (255 - i);
            lookup[i * 3 + 2] = (byte) (i / 2);
        }
        COSArray indexed = new COSArray();
        indexed.add(COSName.INDEXED);
        indexed.add(base);
        indexed.add(COSInteger.get(255));
        indexed.add(new COSString(lookup));
        image.getCOSObject().setItem(COSName.COLORSPACE, indexed);
        return image;
    }

    /**
     * A CalRGB color space with a strong gamma, allowed as /DefaultRGB, that changes the colors.
     * The white point is D50 because PDFBox skips the calibration for D65.
     */
    private static PDColorSpace calRgbColorSpace() throws IOException
    {
        COSDictionary dict = new COSDictionary();
        dict.setItem(COSName.WHITE_POINT, floats(0.9642f, 1f, 0.8249f));
        dict.setItem(COSName.GAMMA, floats(0.3f, 0.3f, 0.3f));
        COSArray colorSpace = new COSArray();
        colorSpace.add(COSName.CALRGB);
        colorSpace.add(dict);
        return PDColorSpace.create(colorSpace);
    }

    /**
     * A stencil mask is painted with the current fill color, so the same image stream drawn in two
     * colors must not share a cached image.
     */
    @Test
    void testStencilWithDifferentColors() throws IOException
    {
        try (PDDocument doc = new PDDocument())
        {
            BufferedImage mask = new BufferedImage(2000, 300, BufferedImage.TYPE_BYTE_BINARY);
            Graphics2D g = mask.createGraphics();
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, 2000, 300);
            g.setColor(Color.BLACK);
            for (int i = 0; i < 40; i++)
            {
                g.fillRect(i * 50, 0, 25, 300);
            }
            g.dispose();
            PDImageXObject stencil = LosslessFactory.createFromImage(doc, mask);
            stencil.getCOSObject().setBoolean(COSName.IMAGE_MASK, true);
            stencil.getCOSObject().removeItem(COSName.COLORSPACE);
            stencil.getCOSObject().setInt(COSName.BITS_PER_COMPONENT, 1);
            Color[] colors = { Color.RED, Color.BLUE, Color.RED };
            for (Color color : colors)
            {
                PDPage page = new PDPage(PDRectangle.A4);
                doc.addPage(page);
                try (PDPageContentStream cs = new PDPageContentStream(doc, page))
                {
                    cs.setNonStrokingColor(color);
                    cs.drawImage(stencil, 0, 2, 595, 89);
                }
            }
            PDFRenderer plain = new PDFRenderer(doc);
            PDFRenderer cached = cachedRenderer(doc, -1);
            for (int i = 0; i < colors.length; i++)
            {
                assertSamePixels(plain.renderImageWithDPI(i, 96), cached.renderImageWithDPI(i, 96),
                        "stencil page " + i);
            }
        }
    }

    /**
     * A transfer function from the graphics state is applied to the image before it is scaled, so
     * the image drawn with a transfer function must not share a cached image with the same image
     * drawn without one.
     */
    @Test
    void testTransferFunction() throws IOException
    {
        try (PDDocument doc = new PDDocument())
        {
            PDImageXObject image = LosslessFactory.createFromImage(doc, createImage(2000, 300));
            // inverts the colors
            COSDictionary function = new COSDictionary();
            function.setInt(COSName.FUNCTION_TYPE, 2);
            function.setItem(COSName.DOMAIN, floats(0, 1));
            function.setItem(COSName.C0, floats(1));
            function.setItem(COSName.C1, floats(0));
            function.setInt(COSName.N, 1);
            PDExtendedGraphicsState gs = new PDExtendedGraphicsState();
            gs.setTransfer(function);
            for (int i = 0; i < 3; i++)
            {
                PDPage page = new PDPage(PDRectangle.A4);
                doc.addPage(page);
                try (PDPageContentStream cs = new PDPageContentStream(doc, page))
                {
                    if (i == 1)
                    {
                        cs.setGraphicsStateParameters(gs);
                    }
                    cs.drawImage(image, 0, 2, 595, 89);
                }
            }
            PDFRenderer plain = new PDFRenderer(doc);
            BufferedImage page0 = plain.renderImageWithDPI(0, 96);
            BufferedImage page1 = plain.renderImageWithDPI(1, 96);
            assertNotEquals(Color.WHITE.getRGB(), page1.getRGB(300, page1.getHeight() - 20),
                    "the image must be drawn");
            assertNotEquals(page0.getRGB(300, page0.getHeight() - 20),
                    page1.getRGB(300, page1.getHeight() - 20),
                    "the transfer function must change the colors");
            CountingRenderer cached = new CountingRenderer(doc);
            for (int i = 0; i < 3; i++)
            {
                assertSamePixels(plain.renderImageWithDPI(i, 96), cached.renderImageWithDPI(i, 96),
                        "transfer function page " + i);
            }
            // page 0 is scaled and cached, page 1 is scaled without the cache, page 2 is a hit
            assertEquals(2, cached.calls);
        }
    }

    /**
     * Inline images have no stream identity, so they are scaled every time.
     */
    @Test
    void testInlineImage() throws IOException
    {
        try (PDDocument doc = new PDDocument())
        {
            BufferedImage bim = createImage(2000, 300);
            byte[] data = new byte[2000 * 300 * 3];
            int pos = 0;
            for (int y = 0; y < 300; y++)
            {
                for (int x = 0; x < 2000; x++)
                {
                    int rgb = bim.getRGB(x, y);
                    data[pos++] = (byte) (rgb >> 16);
                    data[pos++] = (byte) (rgb >> 8);
                    data[pos++] = (byte) rgb;
                }
            }
            for (int i = 0; i < 3; i++)
            {
                PDPage page = new PDPage(PDRectangle.A4);
                doc.addPage(page);
                COSDictionary params = new COSDictionary();
                params.setInt(COSName.W, 2000);
                params.setInt(COSName.H, 300);
                params.setInt(COSName.BPC, 8);
                params.setItem(COSName.CS, COSName.RGB);
                PDInlineImage inlineImage = new PDInlineImage(params, data, page.getResources());
                try (PDPageContentStream cs = new PDPageContentStream(doc, page))
                {
                    cs.drawImage(inlineImage, 0, 2, 595, 89);
                }
            }
            PDFRenderer plain = new PDFRenderer(doc);
            CountingRenderer cached = new CountingRenderer(doc);
            for (int i = 0; i < 3; i++)
            {
                assertSamePixels(plain.renderImageWithDPI(i, 96), cached.renderImageWithDPI(i, 96),
                        "inline image page " + i);
            }
            assertEquals(3, cached.calls);
        }
    }

    /**
     * With subsampling, different subsampling factors could give decoded images of equal size but
     * different pixels, so nothing is cached.
     */
    @Test
    void testSubsampling() throws IOException
    {
        try (PDDocument doc = createDocument())
        {
            PDFRenderer plain = new PDFRenderer(doc);
            plain.setSubsamplingAllowed(true);
            CountingRenderer cached = new CountingRenderer(doc);
            cached.setSubsamplingAllowed(true);
            for (int i = 0; i < doc.getNumberOfPages(); i++)
            {
                assertSamePixels(plain.renderImageWithDPI(i, 96), cached.renderImageWithDPI(i, 96),
                        "subsampling page " + i);
            }
            assertEquals(cached.uncachedCalls(doc, 96), cached.calls);
        }
    }

    /**
     * The scaling is done by an overridden {@link PDFRenderer#getScaledImage} and its result is
     * cached: the same image drawn at the same size on several pages is scaled only once. A result
     * with a wrong size is not cached.
     */
    @Test
    void testOverriddenScaling() throws IOException
    {
        try (PDDocument doc = new PDDocument())
        {
            PDImageXObject image = LosslessFactory.createFromImage(doc, createImage(2000, 300));
            for (int i = 0; i < 3; i++)
            {
                PDPage page = new PDPage(PDRectangle.A4);
                doc.addPage(page);
                try (PDPageContentStream cs = new PDPageContentStream(doc, page))
                {
                    cs.drawImage(image, 0, 2, 595, 89);
                }
            }
            CountingRenderer cached = new CountingRenderer(doc);
            PDFRenderer plain = new PDFRenderer(doc);
            for (int i = 0; i < 3; i++)
            {
                assertSamePixels(plain.renderImageWithDPI(i, 96), cached.renderImageWithDPI(i, 96),
                        "page " + i);
            }
            assertEquals(1, cached.calls);

            List<String> wrongSizeCalls = new ArrayList<>();
            PDFRenderer wrongSize = new PDFRenderer(doc)
            {
                @Override
                protected Image getScaledImage(PDImage pdImage, BufferedImage image, int width,
                        int height)
                {
                    wrongSizeCalls.add(width + "x" + height);
                    return new BufferedImage(width + 1, height, BufferedImage.TYPE_INT_RGB);
                }
            };
            wrongSize.setScaledImageCacheEnabled(true);
            for (int i = 0; i < 3; i++)
            {
                wrongSize.renderImageWithDPI(i, 96);
            }
            assertEquals(3, wrongSizeCalls.size());
        }
    }

    /**
     * A renderer with the cache enabled that counts the calls of getScaledImage().
     */
    private static class CountingRenderer extends PDFRenderer
    {
        private int calls;

        CountingRenderer(PDDocument doc)
        {
            super(doc);
            setScaledImageCacheEnabled(true);
        }

        @Override
        protected Image getScaledImage(PDImage pdImage, BufferedImage image, int width, int height)
        {
            calls++;
            return super.getScaledImage(pdImage, image, width, height);
        }

        /**
         * Number of calls of getScaledImage() when rendering all pages without the cache.
         */
        int uncachedCalls(PDDocument doc, float dpi) throws IOException
        {
            CountingRenderer renderer = new CountingRenderer(doc);
            renderer.setScaledImageCacheEnabled(false);
            renderer.setSubsamplingAllowed(isSubsamplingAllowed());
            for (int i = 0; i < doc.getNumberOfPages(); i++)
            {
                renderer.renderImageWithDPI(i, dpi);
            }
            return renderer.calls;
        }
    }

    private static COSArray floats(float... values)
    {
        COSArray array = new COSArray();
        for (float value : values)
        {
            array.add(new COSFloat(value));
        }
        return array;
    }

    private static PDFRenderer cachedRenderer(PDDocument doc, long maxBytes)
    {
        PDFRenderer renderer = new PDFRenderer(doc);
        renderer.setScaledImageCacheEnabled(true);
        if (maxBytes > 0)
        {
            renderer.setScaledImageCacheMaxBytes(maxBytes);
        }
        return renderer;
    }

    private static void assertSamePixels(BufferedImage expected, BufferedImage actual,
            String message)
    {
        assertEquals(expected.getWidth(), actual.getWidth(), message);
        assertEquals(expected.getHeight(), actual.getHeight(), message);
        int w = expected.getWidth();
        int h = expected.getHeight();
        assertArrayEquals(expected.getRGB(0, 0, w, h, null, 0, w),
                actual.getRGB(0, 0, w, h, null, 0, w), message);
    }

    /**
     * A large image drawn small on every page (like a logo or footer), on pages with different
     * rotations, plus the same image drawn twice in different sizes, rotated, skewed and mirrored.
     */
    private static PDDocument createDocument() throws IOException
    {
        PDDocument doc = new PDDocument();
        PDImageXObject image = LosslessFactory.createFromImage(doc, createImage(2000, 300));
        int[] rotations = { 0, 90, 180, 270, 0, 0 };
        for (int i = 0; i < rotations.length; i++)
        {
            PDPage page = new PDPage(PDRectangle.A4);
            page.setRotation(rotations[i]);
            doc.addPage(page);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page))
            {
                cs.drawImage(image, 0, 2, 595, 89);
                cs.drawImage(image, 300, 700, 200, 30);
                if (i == 4)
                {
                    cs.saveGraphicsState();
                    cs.transform(Matrix.getRotateInstance(Math.toRadians(30), 200, 400));
                    cs.drawImage(image, 0, 0, 300, 45);
                    cs.restoreGraphicsState();
                }
                if (i == 5)
                {
                    cs.saveGraphicsState();
                    cs.transform(new Matrix(1, 0, 0.4f, 1, 100, 500));
                    cs.drawImage(image, 0, 0, 250, 40);
                    cs.restoreGraphicsState();
                    cs.drawImage(image, 450, 300, -300, 45);
                }
            }
        }
        return doc;
    }

    private static BufferedImage createImage(int w, int h)
    {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setPaint(new GradientPaint(0, 0, new Color(20, 90, 200), w, h, new Color(240, 200, 40)));
        g.fillRect(0, 0, w, h);
        g.setColor(Color.WHITE);
        for (int i = 0; i < 40; i++)
        {
            g.drawLine(i * w / 40, 0, w - i * w / 40, h);
        }
        g.dispose();
        return img;
    }
}
