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
package org.apache.pdfbox.pdmodel.font;

import java.awt.geom.GeneralPath;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.apache.logging.log4j.Logger;
import org.apache.fontbox.ttf.HorizontalMetricsTable;
import org.apache.fontbox.ttf.TrueTypeFont;
import org.apache.fontbox.util.BoundingBox;
import org.apache.logging.log4j.LogManager;

import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSNumber;
import org.apache.pdfbox.cos.COSObject;
import org.apache.pdfbox.cos.COSStream;
import org.apache.pdfbox.pdmodel.ResourceCache;
import org.apache.pdfbox.pdmodel.common.COSObjectable;
import org.apache.pdfbox.util.Matrix;
import org.apache.pdfbox.util.Vector;

/**
 * A CIDFont. A CIDFont is a PDF object that contains information about a CIDFont program. Although
 * its Type value is Font, a CIDFont is not actually a font.
 *
 * <p>It is not usually necessary to use this class directly, prefer {@link PDType0Font}.
 *
 * @author Ben Litchfield
 */
public abstract class PDCIDFont implements COSObjectable
{
    private static final Logger LOG = LogManager.getLogger(PDCIDFont.class);

    private final Map<Integer, Float> widths = new HashMap<>();
    private final Map<Integer, Float> codeToWidth = new HashMap<>();
    private float defaultWidth;
    private float averageWidth;

    // vertical displacement, individual values
    private final Map<Integer, Float> verticalDisplacementY = new HashMap<>();
    // position vectors, individual values
    private final Map<Integer, Vector> positionVectors = new HashMap<>();
    // cid-ranges for verticalDisplacements and positionVectors
    private final List<VerticalDisplacementRange> displacementRanges = new ArrayList<>();
    // cid-ranges for horizontal widths
    private final List<WidthRange> widthRanges = new ArrayList<>();
    // Using ranges instead of just storing the widths was done because of OOM conditions
    // in PDFBOX-6319 and PDFBOX-6175.
    // The code changes result in different behavior if ranges overlap, or
    // if ranges and individual widths overlap, and individual widths are considered first.
    // The new behavior may be slightly slower. Claude suggests to use a TreeMap keyed by range
    // and use floorEntry() to find the match, but it needs to trim or split ranges on insert
    // which adds complexity to our code.
    // Another alternative would be to use the old behavior for small ranges.

    // Widths of a font that is being embedded: its /W entry was made from these, so there is no
    // need to read it into the two collections above. Null for all other fonts.
    private HorizontalMetricsTable programWidths;
    private int programGlyphCount;
    private float programScaling;

    private final float[] dw2 = { 880, -1000 };

    protected final COSDictionary dict;
    protected boolean isEmbedded;
    protected boolean isDamaged;

    private final PDFontDescriptor fontDescriptor;

    /**
     * Constructor.
     *
     * @param fontDictionary The font dictionary according to the PDF specification.
     * @param resourceCache ResourceCache, can be null.
     * 
     * @throws IOException if the font could not be read
     */
    PDCIDFont(COSDictionary fontDictionary, ResourceCache resourceCache) throws IOException
    {
        this(fontDictionary, resourceCache, null);
    }

    /**
     * Constructor.
     *
     * @param fontDictionary The font dictionary according to the PDF specification.
     * @param resourceCache ResourceCache, can be null.
     * @param program The font program that the /W entry was made from, its GIDs are the CIDs of
     * this font; null to read the widths from the /W entry.
     *
     * @throws IOException if the font program could not be read
     */
    PDCIDFont(COSDictionary fontDictionary, ResourceCache resourceCache, TrueTypeFont program)
            throws IOException
    {
        this.dict = fontDictionary;
        if (program != null)
        {
            programWidths = program.getHorizontalMetrics();
            programGlyphCount = program.getNumberOfGlyphs();
            programScaling = 1000f / program.getHeader().getUnitsPerEm();
        }
        else
        {
            readWidths();
        }
        readDW2();
        readVerticalDisplacements();
        
        PDFontDescriptor fd = null;
        COSObject fdIndirectObject = dict.getCOSObject(COSName.FONT_DESC);
        if (fdIndirectObject != null && resourceCache != null)
        {
            fd = resourceCache.getFontDescriptor(fdIndirectObject);
        }
        if (fd == null)
        {
            COSDictionary fdDict = dict.getCOSDictionary(COSName.FONT_DESC);
            if (fdDict != null)
            {
                fd = new PDFontDescriptor(fdDict);
                if (resourceCache != null && fdIndirectObject != null)
                {
                    resourceCache.put(fdIndirectObject, fd);
                }
            }
        }
        fontDescriptor = fd;
    }

    private boolean hasProgramWidth(int cid)
    {
        return programWidths != null && cid >= 0 && cid < programGlyphCount;
    }

    private float getProgramWidth(int cid)
    {
        // rounded like the elements of /W, see PDCIDFontType2Embedder
        return Math.round(programWidths.getAdvanceWidth(cid) * programScaling);
    }

    private void readWidths()
    {
        // see 9.7.4.3, "Glyph Metrics in CIDFonts"
        COSArray wArray = dict.getCOSArray(COSName.W);
        if (wArray != null)
        {
            int size = wArray.size();
            int counter = 0;
            while (counter < size - 1)
            {
                COSBase firstCodeBase = wArray.getObject(counter++);
                if (!(firstCodeBase instanceof COSNumber))
                {
                    LOG.warn("Expected a number array member, got {}", firstCodeBase);
                    continue;
                }
                COSNumber firstCode = (COSNumber) firstCodeBase;
                COSBase next = wArray.getObject(counter++);
                if (next instanceof COSArray)
                {
                    COSArray array = (COSArray) next;
                    int startRange = firstCode.intValue();
                    int arraySize = array.size();
                    for (int i = 0; i < arraySize; i++)
                    {
                        COSBase widthBase = array.getObject(i);
                        if (widthBase instanceof COSNumber)
                        {
                            COSNumber width = (COSNumber) widthBase;
                            widths.put(startRange + i, width.floatValue());
                        }
                        else
                        {
                            LOG.warn("Expected a number array member, got {}", widthBase);
                        }
                    }
                }
                else
                {
                    if (counter >= size)
                    {
                        LOG.warn("premature end of widths array");
                        break;
                    }
                    COSBase secondCodeBase = next;
                    COSBase rangeWidthBase = wArray.getObject(counter++);
                    if (!(secondCodeBase instanceof COSNumber && rangeWidthBase instanceof COSNumber))
                    {
                        LOG.warn("Expected two numbers, got {} and {}", secondCodeBase,
                                rangeWidthBase);
                        continue;
                    }
                    COSNumber secondCode = (COSNumber) secondCodeBase;
                    COSNumber rangeWidth = (COSNumber) rangeWidthBase;
                    int startRange = firstCode.intValue();
                    int endRange = secondCode.intValue();
                    float width = rangeWidth.floatValue();
                    if (endRange >= startRange)
                    {
                        widthRanges.add(new WidthRange(startRange, endRange, width));
                    }
                }
            }
        }
    }

    private void readDW2()
    {
        // default position vector and vertical displacement vector
        COSArray dw2Array = dict.getCOSArray(COSName.DW2);
        if (dw2Array != null && dw2Array.size() >= 2)
        {
            COSBase base0 = dw2Array.getObject(0);
            COSBase base1 = dw2Array.getObject(1);
            if (base0 instanceof COSNumber && base1 instanceof COSNumber)
            {
                dw2[0] = ((COSNumber) base0).floatValue();
                dw2[1] = ((COSNumber) base1).floatValue();
            }
        }
    }

    private void readVerticalDisplacements()
    {
        // vertical metrics for individual CIDs.
        COSArray w2Array = dict.getCOSArray(COSName.W2);
        if (w2Array == null)
        {
            return;
        }
        int i = 0;
        while (i < w2Array.size() - 1)
        {
            COSBase base = w2Array.getObject(i);
            if (!(base instanceof COSNumber))
            {
                ++i;
                continue;
            }
            COSNumber c = (COSNumber) base;
            COSBase next = w2Array.getObject(++i);
            if (next instanceof COSArray)
            {
                COSArray array = (COSArray)next;
                for (int j = 0; j < array.size() - 2; j++)
                {
                    int cid = c.intValue() + j / 3;
                    COSBase w1y = array.getObject(j);
                    COSBase v1x = array.getObject(++j);
                    COSBase v1y = array.getObject(++j);
                    if (!(w1y instanceof COSNumber && v1x instanceof COSNumber && v1y instanceof COSNumber))
                    {
                        LOG.warn("Expected three numbers, got {}, {}, and {}", w1y, v1x, v1y);
                        break;
                    }
                    verticalDisplacementY.put(cid, ((COSNumber) w1y).floatValue());
                    positionVectors.put(cid, new Vector(((COSNumber) v1x).floatValue(), ((COSNumber) v1y).floatValue()));
                }
            }
            else if (next instanceof COSNumber)
            {
                if (i + 3 >= w2Array.size())
                {
                    LOG.warn("Aborting read of 3 elements of /W2 table at index {} with size {}", i, w2Array.size());
                    break;
                }
                int first = c.intValue();
                int last = ((COSNumber) next).intValue();
                COSBase w1y = w2Array.getObject(++i);
                COSBase v1x = w2Array.getObject(++i);
                COSBase v1y = w2Array.getObject(++i);
                if (!(w1y instanceof COSNumber && v1x instanceof COSNumber && v1y instanceof COSNumber))
                {
                    LOG.warn("Expected three numbers, got {}, {}, and {}", w1y, v1x, v1y);
                    break;
                }
                displacementRanges.add(new VerticalDisplacementRange(first, last,
                        new Vector(((COSNumber) v1x).floatValue(), ((COSNumber) v1y).floatValue()),
                        ((COSNumber) w1y).floatValue()));
            }
            ++i;
        }
    }

    @Override
    public COSDictionary getCOSObject()
    {
        return dict;
    }

    /**
     * The PostScript name of the font.
     *
     * @return The postscript name of the font.
     */
    public String getBaseFont()
    {
        return dict.getNameAsString(COSName.BASE_FONT);
    }

    /**
     * Returns the font descriptor, may be null.
     * 
     * @return the font descriptor or null
     */
    public PDFontDescriptor getFontDescriptor()
    {
        return fontDescriptor;
    }

    /**
     * Returns the font matrix, which represents the transformation from glyph space to text space.
     * 
     * @return the font matrix
     */
    protected abstract Matrix getFontMatrix();

    /**
     * Returns the font's bounding box.
     * 
     * @return the bounding box
     * 
     * @throws IOException if the bounding box could not be read
     */
    protected abstract BoundingBox getBoundingBox() throws IOException;

    /**
     * Returns the width of a glyph in the embedded font file.
     *
     * @param code character code
     * @param parent the parent Type0 font.
     * 
     * @return width in glyph space
     * @throws IOException if the font could not be read
     */
    protected abstract float getWidthFromFont(int code, PDType0Font parent) throws IOException;

    /**
     * Returns the height of the given character, in glyph space. This can be expensive to calculate. Results are only
     * approximate.
     * 
     * Warning: This method is deprecated in PDFBox 2.0 because there is no meaningful value which it can return, see
     * {@link PDFontLike#getHeight(int)}
     * 
     * @param code character code
     * @param parent the parent Type0 font.
     * @return the height of the given character
     * @throws IOException if the height could not be read
     */
    @Deprecated
    protected abstract float getHeight(int code, PDType0Font parent) throws IOException;

    /**
     * Returns the glyph path for the given character code.
     *
     * @param code character code in a PDF. Not to be confused with unicode.
     * @param parent the parent Type0 font.
     * 
     * @return the glyph path for the given character code
     * @throws java.io.IOException if the font could not be read
     */
    protected abstract GeneralPath getPath(int code, PDType0Font parent) throws IOException;

    /**
     * Returns the normalized glyph path for the given character code in a PDF. The resulting path is normalized to the
     * PostScript 1000 unit square, and fallback glyphs are returned where appropriate, e.g. for missing glyphs.
     *
     * @param code character code in a PDF. Not to be confused with unicode.
     * @param parent the parent Type0 font.
     * 
     * @return the normalized glyph path for the given character code
     * @throws java.io.IOException if the font could not be read
     */
    protected abstract GeneralPath getNormalizedPath(int code, PDType0Font parent)
            throws IOException;

    /**
     * Returns the grid-fitted (TrueType-hinted) normalized glyph path for the given character code at
     * the given ppem, or {@code null} if hinting does not apply. Like
     * {@link #getNormalizedPath(int, PDType0Font)} the result is normalized to the 1000 unit square.
     * Only a descendant with embedded TrueType outlines can hint, so this returns {@code null} unless
     * overridden.
     *
     * @param code character code in a PDF. Not to be confused with unicode.
     * @param ppem the pixels-per-em the glyph will be rendered at
     * @param parent the parent Type0 font.
     *
     * @return the hinted normalized glyph path, or null to use the unhinted path
     * @throws java.io.IOException if the font could not be read
     */
    protected GeneralPath getHintedNormalizedPath(int code, int ppem, PDType0Font parent)
            throws IOException
    {
        return null;
    }

    /**
     * Returns true if this font contains a glyph for the given character code in a PDF.
     *
     * @param code character code in a PDF. Not to be confused with unicode.
     * @param parent the parent Type0 font.
     * 
     * @return true if this font contains a glyph for the given character code
     * @throws java.io.IOException if the font could not be read
     */
    protected abstract boolean hasGlyph(int code, PDType0Font parent) throws IOException;

    /**
     * Returns true if the font file is embedded in the PDF.
     * 
     * @return true if the font file is embedded in the PDF
     */
    public boolean isEmbedded()
    {
        return isEmbedded;
    }

    /**
     * Returns true if the embedded font file is damaged.
     * 
     * @return true if the embedded font file is damaged
     */
    public boolean isDamaged()
    {
        return isDamaged;
    }

    /**
     * This will get the default width. The default value for the default width is 1000.
     *
     * @return The default width for the glyphs in this font.
     */
    private float getDefaultWidth()
    {
        if (Float.compare(defaultWidth, 0) == 0)
        {
            COSBase base = dict.getDictionaryObject(COSName.DW);
            if (base instanceof COSNumber)
            {
                defaultWidth = ((COSNumber) base).floatValue();
            }
            else
            {
                defaultWidth = 1000;
            }
        }
        return defaultWidth;
    }

    /**
     * Returns the default position vector (v).
     *
     * @param cid CID
     */
    private Vector getDefaultPositionVector(int cid)
    {
        return new Vector(getWidthForCID(cid) / 2, dw2[0]);
    }

    private float getWidthForCID(int cid)
    {
        if (hasProgramWidth(cid))
        {
            return getProgramWidth(cid);
        }
        Float width = widths.get(cid);
        if (width == null)
        {
            WidthRange widthRange = widthRanges.stream() //
                    .filter(wr -> wr.rangeMatches(cid)) //
                    .findFirst().orElse(null);
            if (widthRange != null)
            {
                width = widthRange.getWidth();
            }
            else
            {
                width = getDefaultWidth();
            }
        }
        return width;
    }

    /**
     * Returns true if the Font dictionary specifies an explicit width for the given glyph. This includes Width, W but
     * not default widths entries.
     * 
     * @param code character code
     * @param parent the parent Type0 font.
     * 
     * @return true if the Font dictionary specifies an explicit width for the given glyph
     */
    protected boolean hasExplicitWidth(int code, PDType0Font parent)
    {
        int cid = codeToCID(code, parent);
        return hasProgramWidth(cid) || widths.containsKey(cid)
                || widthRanges.stream().anyMatch(wr -> wr.rangeMatches(cid));
    }

    /**
     * Returns the position vector (v), in text space, for the given character. This represents the position of vertical
     * origin relative to horizontal origin, for horizontal writing it will always be (0, 0). For vertical writing both
     * x and y are set.
     *
     * @param code character code
     * @param parent the parent Type0 font.
     * 
     * @return position vector
     */
    protected Vector getPositionVector(int code, PDType0Font parent)
    {
        int cid = codeToCID(code, parent);
        Vector v = positionVectors.get(cid);
        if (v == null)
        {
            VerticalDisplacementRange vdRange = displacementRanges.stream() //
                    .filter(vdr -> vdr.rangeMatches(cid)) //
                    .findFirst().orElse(null);
            if (vdRange != null)
            {
                v = vdRange.getPositionVector();
            }
            else
            {
                v = getDefaultPositionVector(cid);
            }
        }
        return v;
    }

    /**
     * Returns the y-component of the vertical displacement vector (w1).
     *
     * @param code character code
     * @param parent the parent Type0 font.
     * 
     * @return w1y
     */
    protected float getVerticalDisplacementVectorY(int code, PDType0Font parent)
    {
        int cid = codeToCID(code, parent);
        Float w1y = verticalDisplacementY.get(cid);
        if (w1y == null)
        {
            VerticalDisplacementRange vdRange = displacementRanges.stream() //
                    .filter(vdr -> vdr.rangeMatches(cid)) //
                    .findFirst().orElse(null);
            if (vdRange != null)
            {
                w1y = vdRange.getVerticalDisplacement();
            }
            else
            {
                w1y = dw2[1];
            }
        }
        return w1y;
    }

    /**
     * Returns the advance width of the given character, in glyph space.
     * <p>
     * 
     * If you want the visual bounds of the glyph then call getPath(..) on the appropriate PDFont subclass to retrieve
     * the glyph outline as a GeneralPath instead. See the cyan rectangles in the <b>DrawPrintTextLocations.java</b>
     * example to see this in action.
     *
     * @param code character code
     * @param parent the parent Type0 font.
     * 
     * @return the width of the given character
     */
    protected float getWidth(int code, PDType0Font parent)
    {
        // these widths are supposed to be consistent with the actual widths given in the CIDFont
        // program, but PDFBOX-563 shows that when they are not, Acrobat overrides the embedded
        // font widths with the widths given in the font dictionary
        return codeToWidth.computeIfAbsent(code, key -> getWidthForCID(codeToCID(key, parent)));
    }

    // todo: this method is highly suspicious, the average glyph width is not usually a good metric
    public float getAverageFontWidth()
    {
        if (Float.compare(averageWidth, 0) == 0)
        {
            float totalWidths = 0.0f;
            long characterCount = 0;
            for (int cid = 0; hasProgramWidth(cid); cid++)
            {
                float width = getProgramWidth(cid);
                if (width > 0)
                {
                    totalWidths += width;
                    ++characterCount;
                }
            }
            if (!widths.isEmpty())
            {
                for (Float width : widths.values())
                {
                    if (width > 0)
                    {
                        totalWidths += width;
                        ++characterCount;
                    }
                }
            }
            for (WidthRange widthRange : widthRanges)
            {
                if (widthRange.width > 0)
                {
                    long rangeSize = (long) widthRange.rangeEnd - widthRange.rangeStart + 1;
                    totalWidths += rangeSize * widthRange.width;
                    characterCount += rangeSize;
                }
            }
            if (characterCount != 0)
            {
                averageWidth = totalWidths / characterCount;
            }
            if (averageWidth <= 0 || Float.isNaN(averageWidth))
            {
                averageWidth = getDefaultWidth();
            }
        }
        return averageWidth;
    }

    /**
     * Returns the CIDSystemInfo, or null if it is missing (which isn't allowed but could happen).
     * 
     * @return the CIDSystemInfo, or null
     */
    public PDCIDSystemInfo getCIDSystemInfo()
    {
        COSDictionary cidSystemInfo = dict.getCOSDictionary(COSName.CIDSYSTEMINFO);
        return cidSystemInfo != null ? new PDCIDSystemInfo(cidSystemInfo) : null;
    }
    
    /**
     * Returns the CID for the given character code. If not found then CID 0 is returned.
     *
     * @param code character code
     * @param parent the parent Type0 font.
     * 
     * @return CID
     */
    protected abstract int codeToCID(int code, PDType0Font parent);

    /**
     * Returns the GID for the given character code.
     *
     * @param code character code
     * @param parent the parent Type0 font.
     * 
     * @return GID
     * @throws java.io.IOException if the mapping could not be read
     */
    protected abstract int codeToGID(int code, PDType0Font parent) throws IOException;

    protected abstract byte[] encodeGlyphId(int glyphId);

    /**
     * Encodes the given Unicode code point for use in a PDF content stream. Content streams use a multi-byte encoding
     * with 1 to 4 bytes.
     *
     * <p>
     * This method is called when embedding text in PDFs and when filling in fields.
     *
     * @param unicode Unicode code point.
     * @param parent the parent Type0 font.
     * 
     * @return Array of 1 to 4 PDF content stream bytes.
     */
    protected byte[] encode(int unicode, PDType0Font parent)
    {
        if (this instanceof PDCIDFontType0)
        {
            // todo: we can use a known character collection CMap for a CIDFont
            // and an Encoding for Type 1-equivalent
            throw new UnsupportedOperationException();
        }
        return ((PDCIDFontType2) this).encode(unicode, parent);
    }

    final int[] readCIDToGIDMap() throws IOException
    {
        int[] cid2gid = null;
        COSStream stream = dict.getCOSStream(COSName.CID_TO_GID_MAP);
        if (stream != null)
        {
            byte[] mapAsBytes;
            try (InputStream is = stream.createInputStream())
            {
                mapAsBytes = is.readAllBytes();
            }
            int numberOfInts = mapAsBytes.length / 2;
            cid2gid = new int[numberOfInts];
            int offset = 0;
            for (int index = 0; index < numberOfInts; index++)
            {
                int gid = (mapAsBytes[offset] & 0xff) << 8 | mapAsBytes[offset + 1] & 0xff;
                cid2gid[index] = gid;
                offset += 2;
            }
        }
        return cid2gid;
    }

    private static class VerticalDisplacementRange
    {
        final int rangeStart;
        final int rangeEnd;
        final Vector positionVector;
        final float verticalDisplacment;

        public VerticalDisplacementRange(int start, int end, Vector vector, float displacement)
        {
            rangeStart = start;
            rangeEnd = end;
            positionVector = vector;
            verticalDisplacment = displacement;
        }

        public boolean rangeMatches(int value)
        {
            return value >= rangeStart && value <= rangeEnd;
        }

        public Vector getPositionVector()
        {
            return positionVector;
        }

        public float getVerticalDisplacement()
        {
            return verticalDisplacment;
        }
    }

    private static class WidthRange
    {
        final int rangeStart;
        final int rangeEnd;
        final float width;

        public WidthRange(int start, int end, float width)
        {
            rangeStart = start;
            rangeEnd = end;
            this.width = width;
        }

        public boolean rangeMatches(int value)
        {
            return value >= rangeStart && value <= rangeEnd;
        }

        public float getWidth()
        {
            return width;
        }
    }
}
