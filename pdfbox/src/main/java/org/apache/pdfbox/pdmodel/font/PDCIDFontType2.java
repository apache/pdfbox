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

import java.awt.geom.AffineTransform;
import java.awt.geom.GeneralPath;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;
import org.apache.fontbox.cff.CFFCIDFont;
import org.apache.fontbox.cff.CFFFont;
import org.apache.fontbox.cff.Type2CharString;
import org.apache.fontbox.cmap.CMap;
import org.apache.fontbox.ttf.CmapLookup;
import org.apache.fontbox.ttf.GlyphData;
import org.apache.fontbox.ttf.OTFParser;
import org.apache.fontbox.ttf.OpenTypeFont;
import org.apache.fontbox.ttf.TTFParser;
import org.apache.fontbox.ttf.TrueTypeFont;
import org.apache.fontbox.util.BoundingBox;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.io.RandomAccessRead;
import org.apache.pdfbox.pdmodel.ResourceCache;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.common.PDStream;
import org.apache.pdfbox.util.Matrix;

/**
 * Type 2 CIDFont (TrueType).
 * 
 * @author Ben Litchfield
 */
public class PDCIDFontType2 extends PDCIDFont
{
    private static final Logger LOG = LogManager.getLogger(PDCIDFontType2.class);

    private final TrueTypeFont ttf;
    private final OpenTypeFont otf;
    private final int[] cid2gid;
    private final CmapLookup cmap; // may be null
    // PDFBOX-6293: substitute is CID-keyed with a different ROS: this font's CIDs are meaningless in it,
    // resolve glyphs via Unicode instead (only when ordering is identity)
    private final boolean isForeignCIDSubstitute;
    private boolean hasEqualName = false;
    private boolean warnedOnce = false;
    private Matrix fontMatrix;
    private BoundingBox fontBBox;
    private final Set<Integer> noMapping = new HashSet<>();

    /**
     * Constructor.
     * 
     * @param fontDictionary The font dictionary according to the PDF specification.
     * @param resourceCache ResourceCache, can be null.
     * 
     * @throws IOException if the font could not be read
     */
    public PDCIDFontType2(COSDictionary fontDictionary, ResourceCache resourceCache)
            throws IOException
    {
        this(fontDictionary, null, resourceCache);
    }
    
    /**
     * Constructor.
     * 
     * @param fontDictionary The font dictionary according to the PDF specification.
     * @param trueTypeFont The true type font used to create the parent font
     * @param resourceCache ResourceCache, can be null.
     * 
     * @throws IOException if the font could not be read
     */
    public PDCIDFontType2(COSDictionary fontDictionary, TrueTypeFont trueTypeFont,
            ResourceCache resourceCache) throws IOException
    {
        this(fontDictionary, trueTypeFont, resourceCache, false);
    }

    /**
     * Constructor.
     *
     * @param fontDictionary The font dictionary according to the PDF specification.
     * @param trueTypeFont The true type font used to create the parent font
     * @param resourceCache ResourceCache, can be null.
     * @param widthsFromProgram true if the /W entry was made from the widths of trueTypeFont, so
     * that it doesn't have to be read
     *
     * @throws IOException if the font could not be read
     */
    PDCIDFontType2(COSDictionary fontDictionary, TrueTypeFont trueTypeFont,
            ResourceCache resourceCache, boolean widthsFromProgram) throws IOException
    {
        super(fontDictionary, resourceCache, widthsFromProgram ? trueTypeFont : null);
        if (trueTypeFont != null)
        {
            ttf = trueTypeFont;
            otf = trueTypeFont instanceof OpenTypeFont
                    && ((OpenTypeFont) trueTypeFont).isSupportedOTF() ? (OpenTypeFont) trueTypeFont
                            : null;
            isEmbedded = true;
            isDamaged = false;
        }
        else
        {
            boolean fontIsDamaged = false;
            TrueTypeFont ttfFont = null;
            PDStream stream = null;
            PDFontDescriptor fd = getFontDescriptor();
            if (fd != null)
            {
                stream = fd.getFontFile2();
                if (stream == null)
                {
                    stream = fd.getFontFile3();
                }
                if (stream == null)
                {
                    // Acrobat looks in FontFile too, even though it is not in the spec, see PDFBOX-2599
                    stream = fd.getFontFile();
                }
            }
            if (stream != null)
            {
                try
                {
                    // embedded OTF or TTF
                    RandomAccessRead view = stream.getCOSObject().createView();
                    TTFParser ttfParser = getParser(view, true);
                    ttfFont = ttfParser.parse(view);
                    ttfFont.close();
                }
                catch (IOException e)
                {
                    fontIsDamaged = true;
                    LOG.warn(() -> "Could not read embedded OTF for font " + getBaseFont(), e);
                }
                if (ttfFont instanceof OpenTypeFont && !((OpenTypeFont) ttfFont).isSupportedOTF())
                {
                    // the OpenType font contains CFF2 outlines which are not supported yet
                    ttfFont = null;
                    fontIsDamaged = true;
                    LOG.warn(
                            "Found an OpenType font using CFF2 outlines which are not supported {}",
                            fd.getFontName());
                }

            }
            isEmbedded = ttfFont != null;
            isDamaged = fontIsDamaged;
    
            if (ttfFont == null)
            {
                ttfFont = findFontOrSubstitute();
            }
            otf = ttfFont instanceof OpenTypeFont && ((OpenTypeFont) ttfFont).isSupportedOTF()
                    ? (OpenTypeFont) ttfFont : null;
            ttf = ttfFont;
        }
        cmap = ttf.getUnicodeCmapLookup(false);
        cid2gid = readCIDToGIDMap();
        isForeignCIDSubstitute = !isEmbedded && isForeignCIDFont(otf);
        initNameEquality();
    }

    private void initNameEquality() throws IOException
    {
        String name = getBaseFont();
        String ttfName = ttf.getName();
        if (name == null || ttfName == null)
        {
            return;
        }
        if (name.equals(ttfName))
        {
            hasEqualName = true;
            return;
        }
        name = name.replaceAll("[,-]", "");
        ttfName = ttfName.replaceAll("[,-]", "");
        if (ttfName.startsWith(name) || name.startsWith(ttfName)) // e.g. Arial/ArialMT, Tahoma,Italic/Tahoma
        {
            hasEqualName = true;
            return;
        }
        if (!isEmbedded && !hasEqualName)
        {
            LOG.debug("name: {}, ttfName: {} not equal", name, ttfName);
        }
    }

    private boolean isForeignCIDFont(OpenTypeFont substitute) throws IOException
    {
        if (substitute == null || !substitute.isPostScript() ||
            !(substitute.getCFF().getFont() instanceof CFFCIDFont))
        {
            return false;
        }
        CFFCIDFont cff = (CFFCIDFont) substitute.getCFF().getFont();
        PDCIDSystemInfo ros = getCIDSystemInfo();
        return "Identity".equals(cff.getOrdering()) && (ros == null ||
            !Objects.equals(ros.getRegistry(), cff.getRegistry()) ||
            !Objects.equals(ros.getOrdering(), cff.getOrdering()));
    }

    private TrueTypeFont findFontOrSubstitute() throws IOException
    {
        TrueTypeFont ttfFont;

        CIDFontMapping mapping = FontMappers.instance().getCIDFont(getBaseFont(),
                getFontDescriptor(), getCIDSystemInfo());
        if (mapping.isCIDFont())
        {
            ttfFont = mapping.getFont();
        }
        else
        {
            ttfFont = (TrueTypeFont) mapping.getTrueTypeFont();
            if (ttfFont == null)
            {
                // shouldn't happen?!
                throw new IOException("mapping.getTrueTypeFont() returns null, please report");
            }
        }
        if (mapping.isFallback())
        {
            LOG.warn("Using fallback font {} for CID-keyed TrueType font {}", ttfFont.getName(),
                    getBaseFont());
        }
        return ttfFont;
    }

    @Override
    public Matrix getFontMatrix()
    {
        if (fontMatrix == null)
        {
            // 1000 upem, this is not strictly true
            fontMatrix = new Matrix(0.001f, 0, 0, 0.001f, 0, 0);
        }
        return fontMatrix;
    }

    @Override
    public BoundingBox getBoundingBox() throws IOException
    {
        if (fontBBox == null)
        {
            fontBBox = generateBoundingBox();
        }
        return fontBBox;
    }

    private BoundingBox generateBoundingBox() throws IOException
    {
        if (getFontDescriptor() != null)
        {
            PDRectangle bbox = getFontDescriptor().getFontBoundingBox();
            if (bbox != null &&
                    (Float.compare(bbox.getLowerLeftX(), 0) != 0 || 
                     Float.compare(bbox.getLowerLeftY(), 0) != 0 ||
                     Float.compare(bbox.getUpperRightX(), 0) != 0 ||
                     Float.compare(bbox.getUpperRightY(), 0) != 0))
            {
                return new BoundingBox(bbox.getLowerLeftX(), bbox.getLowerLeftY(),
                                       bbox.getUpperRightX(), bbox.getUpperRightY());
            }
        }
        return ttf.getFontBBox();
    }

    @Override
    protected int codeToCID(int code, PDType0Font parent)
    {
        CMap cMap = parent.getCMap();

        // Acrobat allows bad PDFs to use Unicode CMaps here instead of CID CMaps, see PDFBOX-1283
        if (!cMap.hasCIDMappings() && cMap.hasUnicodeMappings())
        {
            String unicode = cMap.toUnicode(code);
            if (unicode != null)
            {
                return unicode.codePointAt(0); // actually: code -> CID
            }
        }

        return cMap.toCID(code);
    }

    /**
     * Returns the GID for the given character code.
     *
     * @param code character code
     * @return GID
     * @throws IOException if the mapping could not be read
     */
    @Override
    protected int codeToGID(int code, PDType0Font parent) throws IOException
    {
        if (!isEmbedded)
        {
            // The conforming reader shall select glyphs by translating characters from the
            // encoding specified by the predefined CMap to one of the encodings in the TrueType
            // font's 'cmap' table. The means by which this is accomplished are implementation-
            // dependent.
            // omit the CID2GID mapping if the embedded font is replaced by an external font
            String name = getBaseFont();
            if (cid2gid == null && parent.getCMap() != null && "Identity".equals(parent.getCMap().getOrdering()) && hasEqualName)
            {
                // PDFBOX-6288, PDFBOX-5384: treat CID as GID for missing fonts if we have the correct font
                if (!warnedOnce)
                {
                    LOG.warn("Using non-embedded CID2GID identity for font {} / {}", name, ttf.getName());
                    warnedOnce = true;
                }
                return code < ttf.getNumberOfGlyphs() ? code : 0;
            }
            if (cid2gid != null && !isDamaged && name != null && hasEqualName)
            {
                // Acrobat allows non-embedded GIDs - todo: can we find a test PDF for this?
                // PDFBOX-5612: should happen only if it's really the same font
                if (!warnedOnce)
                {
                    LOG.warn("Using non-embedded GIDs in font {}", getBaseFont());
                    warnedOnce = true;
                }
                int cid = codeToCID(code, parent);
                if (cid < cid2gid.length)
                {
                    return cid2gid[cid];
                }
                else
                {
                    return 0;
                }
            }
            else
            {
                // fallback to the ToUnicode CMap, test with PDFBOX-1422 and PDFBOX-2560
                String unicode = parent.toUnicode(code);
                if (unicode == null)
                {
                    if (!noMapping.contains(code))
                    {
                        // we keep track of which warnings have been issued, so we don't log multiple times
                        noMapping.add(code);
                        LOG.warn("Failed to find a character mapping for {} in {}", code,
                                getBaseFont());
                    }
                    // Acrobat is willing to use the CID as a GID, even when the font isn't embedded
                    // see PDFBOX-2599
                    return codeToCID(code, parent);
                }
                else if (otf != null && otf.isPostScript() && !isForeignCIDSubstitute)
                {
                    // "Identity" is the default for CFF-based OpenTypeFonts
                    // (copied from segment below where font is embedded)
                    // PDFBOX-6251 for the file from PDFBOX-122
                    return codeToCID(code, parent);
                }
                else if (unicode.length() > 1)
                {
                    LOG.warn("Trying to map multi-byte character using 'cmap', result will be poor");
                }
                
                // a non-embedded font always has a cmap (otherwise FontMapper won't load it)
                return cmap.getGlyphId(unicode.codePointAt(0));
            }
        }
        else
        {
            // If the TrueType font program is embedded, the Type 2 CIDFont dictionary shall contain
            // a CIDToGIDMap entry that maps CIDs to the glyph indices for the appropriate glyph
            // descriptions in that font program.

            int cid = codeToCID(code, parent);
            if (cid2gid != null)
            {
                // use CIDToGIDMap
                if (cid < cid2gid.length)
                {
                    return cid2gid[cid];
                }
                else
                {
                    return 0;
                }
            }
            else
            {
                // "Identity" is the default for CFF-based OpenTypeFonts
                if (otf != null && otf.isPostScript())
                {
                    return cid;
                }
                // "Identity" is the default for TrueTypeFonts if the CID is within the range
                return cid < ttf.getNumberOfGlyphs() ? cid : 0;
            }
        }
    }

    @Override
    protected float getHeight(int code, PDType0Font parent) throws IOException
    {
        // todo: really we want the BBox, (for text extraction:)
        return (ttf.getHorizontalHeader().getAscender() + -ttf.getHorizontalHeader().getDescender())
                / (float) ttf.getUnitsPerEm(); // todo: shouldn't this be the yMax/yMin?
    }

    @Override
    protected float getWidthFromFont(int code, PDType0Font parent) throws IOException
    {
        int gid = codeToGID(code, parent);
        float width = ttf.getAdvanceWidth(gid);
        int unitsPerEM = ttf.getUnitsPerEm();
        if (unitsPerEM != 1000)
        {
            width *= 1000f / unitsPerEM;
        }
        return width;
    }

    @Override
    protected byte[] encode(int unicode, PDType0Font parent)
    {
        int cid = -1;
        if (isEmbedded)
        {
            // embedded fonts always use CIDToGIDMap, with Identity as the default
            if (parent.getCMap().getName().startsWith("Identity-"))
            {
                if (cmap != null)
                {
                    cid = cmap.getGlyphId(unicode);
                }
            }
            else
            {
                // if the CMap is predefined then there will be a UCS-2 CMap
                if (parent.getCMapUCS2() != null)
                {
                    cid = parent.getCMapUCS2().toCID(unicode);
                }
            }

            // otherwise we require an explicit ToUnicode CMap
            if (cid == -1)
            {
                CMap toUnicodeCMap = parent.getToUnicodeCMap();
                if (toUnicodeCMap != null)
                {
                    byte[] codes = toUnicodeCMap.getCodesFromUnicode(Character.toString((char) unicode));
                    if (codes != null)
                    {
                        return codes;
                    }
                }
                cid = 0;
            }
        }
        else if (!parent.getCMap().getName().startsWith("Identity-") &&
                 parent.getCMap().getName().startsWith("Uni") &&
                 parent.getCMapUCS2() != null)
        {
            // PDFBOX-5953: predefined "Uni...-UCS2/UTF16" CMaps use the raw UTF-16BE
            // Unicode value as their codespace/code by definition (see e.g. the
            // UniGB-UTF16-H resource, whose begincidchar entries map codes that are
            // themselves Unicode code points, e.g. <00a4> to a CID). Writing the
            // substituted font's own glyph index here instead (as done below for the
            // general case) produces a code that decodes to a wrong, essentially
            // arbitrary character once the CID/Unicode round trip in
            // PDCIDFontType2#codeToGID or PDType0Font#toUnicode is applied to it.
            if (unicode > 0xFFFF)
            {
                // PDFBOX-6419: a supplementary code point is a surrogate pair in a UTF-16 CMap
                // and can't be written with a UCS-2 one; encodeGlyphId would keep only its low 16 bits
                if (parent.getCMap().getName().contains("UTF16"))
                {
                    return new String(Character.toChars(unicode)).getBytes(StandardCharsets.UTF_16BE);
                }
                throw new IllegalArgumentException(String.format("U+%04X can't be encoded with %s",
                        unicode, parent.getCMap().getName()));
            }
            cid = unicode;
        }
        else
        {
            // a non-embedded font always has a cmap (otherwise it we wouldn't load it)
            cid = cmap.getGlyphId(unicode); // lgtm[java/dereferenced-value-may-be-null]
        }

        if (cid == 0)
        {
            throw new IllegalArgumentException(
                    String.format("No glyph for U+%04X (%c) in font %s", unicode, (char) unicode,
                            getBaseFont()));
        }

        return encodeGlyphId(cid);
    }

    @Override
    protected byte[] encodeGlyphId(int glyphId)
    {
        // CID is always 2-bytes (16-bit) for TrueType
        return new byte[] { (byte)(glyphId >> 8 & 0xff), (byte)(glyphId & 0xff) };
    }

    /**
     * Returns the embedded or substituted TrueType font. May be an OpenType font if the font is not embedded.
     * 
     * @return the embedded or substituted TrueType font
     */
    public TrueTypeFont getTrueTypeFont()
    {
        return ttf;
    }

    @Override
    protected GeneralPath getPath(int code, PDType0Font parent) throws IOException
    {
        if (otf != null && otf.isPostScript())
        {
            GeneralPath path = getPathFromOutlines(code, parent);
            return path == null ? new GeneralPath() : path;
        }
        int gid = codeToGID(code, parent);
        GlyphData glyph = ttf.getGlyph().getGlyph(gid);
        if (glyph != null)
        {
            return glyph.getPath();
        }
        return new GeneralPath();
    }

    @Override
    protected GeneralPath getHintedNormalizedPath(int code, int ppem, PDType0Font parent)
            throws IOException
    {
        if (!isEmbedded() || (otf != null && otf.isPostScript()))
        {
            return null;
        }
        int gid = codeToGID(code, parent);
        if (gid == 0)
        {
            return null;
        }
        GeneralPath path = ttf.getHintedPath(gid, ppem);
        if (path == null)
        {
            return null;
        }
        if (ttf.getUnitsPerEm() != 1000)
        {
            float scale = 1000f / ttf.getUnitsPerEm();
            path.transform(AffineTransform.getScaleInstance(scale, scale));
        }
        return path;
    }

    @Override
    protected GeneralPath getNormalizedPath(int code, PDType0Font parent) throws IOException
    {
        GeneralPath path;
        if (otf != null && otf.isPostScript())
        {
            path = getPathFromOutlines(code, parent);
        }
        else
        {
            int gid = codeToGID(code, parent);
            path = getPath(code, parent);
            // Acrobat only draws GID 0 for embedded CIDFonts, see PDFBOX-2372
            if (gid == 0 && !isEmbedded())
            {
                path = null;
            }
        }
        if (path == null)
        {
            // empty glyph (e.g. space, newline)
            return new GeneralPath();
        }

        if (ttf.getUnitsPerEm() != 1000)
        {
            float scale = 1000f / ttf.getUnitsPerEm();

            // PDFBOX-5567: clone() to avoid repeated modification on cached path
            path = (GeneralPath) path.clone(); 

            path.transform(AffineTransform.getScaleInstance(scale, scale));
        }
        return path;
    }

    private GeneralPath getPathFromOutlines(int code, PDType0Font parent) throws IOException
    {
        CFFFont cffFont = otf.getCFF().getFont();
        int gid = codeToGID(code, parent);
        Type2CharString type2CharString = cffFont.getType2CharString(gid);
        return type2CharString != null ? type2CharString.getPath() : null;
    }

    @Override
    protected boolean hasGlyph(int code, PDType0Font parent) throws IOException
    {
        return codeToGID(code, parent) != 0;
    }

    private TTFParser getParser(RandomAccessRead randomAccessRead, boolean isEmbedded)
            throws IOException
    {
        long startPos = randomAccessRead.getPosition();
        byte[] tagBytes = new byte[4];
        int remainingBytes = tagBytes.length;
        int amountRead;
        while ((amountRead = randomAccessRead.read(tagBytes, tagBytes.length - remainingBytes,
                remainingBytes)) > 0)
        {
            remainingBytes -= amountRead;
        }
        randomAccessRead.seek(startPos);
        if ("OTTO".equals(new String(tagBytes, StandardCharsets.US_ASCII)))
        {
            return new OTFParser(isEmbedded);
        }
        else
        {
            return new TTFParser(isEmbedded);
        }
    }

}

