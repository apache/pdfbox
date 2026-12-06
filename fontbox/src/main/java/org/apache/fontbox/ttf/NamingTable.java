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
package org.apache.fontbox.ttf;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;

/**
 * This 'name'-table is a required table in a TrueType font.
 *
 * @author Ben Litchfield
 */
public class NamingTable extends TTFTable
{
    /**
     * A tag that identifies this table type.
     */
    public static final String TAG = "name";

    private static final Log LOG = LogFactory.getLog(NamingTable.class);

    private List<NameRecord> nameRecords;

    private Map<Integer, Map<Integer, Map<Integer, Map<Integer, String>>>> lookupTable;

    private String fontFamily = null;
    private String fontSubFamily = null;
    private String psName = null;

    NamingTable()
    {
    }

    /**
     * This will read the required data from the stream.
     *
     * @param ttf The font that is being read.
     * @param data The stream to read the data from.
     * @throws IOException If there is an error reading the data.
     */
    @Override
    void read(TrueTypeFont ttf, TTFDataStream data) throws IOException
    {
        read(ttf, data, false);
        initialized = true;
    }

    /** {@inheritDoc} */
    @Override
    void readHeaders(TrueTypeFont ttf, TTFDataStream data, FontHeaders outHeaders) throws IOException
    {
        read(ttf, data, true);
        outHeaders.setName(psName);
        outHeaders.setFontFamily(fontFamily, fontSubFamily);
    }

    private void read(TrueTypeFont ttf, TTFDataStream data, boolean onlyHeaders) throws IOException
    {
        int formatSelector = data.readUnsignedShort();
        int numberOfNameRecords = data.readUnsignedShort();
        int offsetToStartOfStringStorage = data.readUnsignedShort();
        // each name record has 12 bytes, after a header of 6 bytes
        long maxNumberOfNameRecords = Math.max(0, (getLength() - 6) / 12);
        if (numberOfNameRecords > maxNumberOfNameRecords)
        {
            LOG.warn("The naming table declares " + numberOfNameRecords
                    + " name records, but has only space for " + maxNumberOfNameRecords);
            numberOfNameRecords = (int) maxNumberOfNameRecords;
        }
        nameRecords = new ArrayList<>(numberOfNameRecords);
        for (int i=0; i< numberOfNameRecords; i++)
        {
            NameRecord nr = new NameRecord();
            nr.initData(ttf, data);
            if (!onlyHeaders || isUsefulForOnlyHeaders(nr))
            {
                nameRecords.add(nr);
            }
        }

        // several name records may refer to the same string, it is read only once, and the length
        // of all strings read is limited to a multiple of the table length
        Map<String, String> strings = new HashMap<>();
        long remainingLength = 4 * getLength();
        for (NameRecord nr : nameRecords)
        {
            // don't try to read strings outside of the table, see PDFBOX-2608
            long stringStart = (long) offsetToStartOfStringStorage + nr.getStringOffset();
            if (stringStart + nr.getStringLength() > getLength())
            {
                nr.setString(null);
                continue;
            }
            Charset charset = getCharset(nr);
            String key = stringStart + "/" + nr.getStringLength() + "/" + charset.name();
            String string = strings.get(key);
            if (string == null)
            {
                if (remainingLength >= 0 && nr.getStringLength() > remainingLength)
                {
                    LOG.warn("The strings of the naming table are longer than the table allows,"
                            + " the remaining strings are skipped");
                    remainingLength = -1;
                }
                if (remainingLength < 0)
                {
                    nr.setString(null);
                    continue;
                }
                remainingLength -= nr.getStringLength();
                data.seek(getOffset() + stringStart);
                string = data.readString(nr.getStringLength(), charset);
                strings.put(key, string);
            }
            nr.setString(string);
        }

        lookupTable = new HashMap<>(nameRecords.size());
        fillLookupTable();
        readInterestingStrings();
    }

    private Charset getCharset(NameRecord nr)
    {
        int platform = nr.getPlatformId();
        int encoding = nr.getPlatformEncodingId();
        Charset charset = StandardCharsets.ISO_8859_1;
        if (platform == NameRecord.PLATFORM_WINDOWS && (encoding == NameRecord.ENCODING_WINDOWS_SYMBOL || encoding == NameRecord.ENCODING_WINDOWS_UNICODE_BMP))
        {
            charset = StandardCharsets.UTF_16;
        }
        else if (platform == NameRecord.PLATFORM_UNICODE)
        {
            charset = StandardCharsets.UTF_16;
        }
        else if (platform == NameRecord.PLATFORM_ISO)
        {
            switch (encoding)
            {
                case 0:
                    charset = StandardCharsets.US_ASCII;
                    break;
                case 1:
                    //not sure is this is correct??
                    charset = StandardCharsets.UTF_16BE;
                    break;
                default:
                    break;
            }
        }
        return charset;
    }

    private void fillLookupTable()
    {
        // build multi-dimensional lookup table
        for (NameRecord nr : nameRecords)
        {
            // name id
            Map<Integer, Map<Integer, Map<Integer, String>>> platformLookup = lookupTable.computeIfAbsent(nr.getNameId(), k -> new HashMap<>());
            // platform id
            Map<Integer, Map<Integer, String>> encodingLookup = platformLookup.computeIfAbsent(nr.getPlatformId(), k -> new HashMap<>());
            // encoding id
            Map<Integer, String> languageLookup = encodingLookup.computeIfAbsent(nr.getPlatformEncodingId(), k -> new HashMap<>(1));
            // language id / string
            languageLookup.put(nr.getLanguageId(), nr.getString());
        }
    }

    private void readInterestingStrings()
    {
        // extract strings of interest
        fontFamily = getEnglishName(NameRecord.NAME_FONT_FAMILY_NAME);
        fontSubFamily = getEnglishName(NameRecord.NAME_FONT_SUB_FAMILY_NAME);

        // extract PostScript name, only these two formats are valid
        psName = getName(NameRecord.NAME_POSTSCRIPT_NAME,
                NameRecord.PLATFORM_MACINTOSH,
                NameRecord.ENCODING_MACINTOSH_ROMAN,
                NameRecord.LANGUAGE_MACINTOSH_ENGLISH);
        if (psName == null)
        {
            psName = getName(NameRecord.NAME_POSTSCRIPT_NAME,
                    NameRecord.PLATFORM_WINDOWS,
                    NameRecord.ENCODING_WINDOWS_UNICODE_BMP,
                    NameRecord.LANGUAGE_WINDOWS_EN_US);
        }
        if (psName != null)
        {
            psName = psName.trim();
        }
    }

    private static boolean isUsefulForOnlyHeaders(NameRecord nr)
    {
        int nameId = nr.getNameId();
        // see "psName =" and "getEnglishName()"
        if (nameId == NameRecord.NAME_POSTSCRIPT_NAME
                || nameId == NameRecord.NAME_FONT_FAMILY_NAME
                || nameId == NameRecord.NAME_FONT_SUB_FAMILY_NAME)
        {
            int languageId = nr.getLanguageId();
            return languageId == NameRecord.LANGUAGE_UNICODE
                    || languageId == NameRecord.LANGUAGE_WINDOWS_EN_US;
        }
        return false;
    }

    /**
     * Helper to get English names by best effort.
     */
    private String getEnglishName(int nameId)
    {
        // Unicode, Full, BMP, 1.1, 1.0
        for (int i = 4; i >= 0; i--)
        {
            String nameUni =
                    getName(nameId,
                            NameRecord.PLATFORM_UNICODE,
                            i,
                            NameRecord.LANGUAGE_UNICODE);
            if (nameUni != null)
            {
                return nameUni;
            }
        }

        // Windows, Unicode BMP, EN-US
        String nameWin =
                getName(nameId,
                        NameRecord.PLATFORM_WINDOWS,
                        NameRecord.ENCODING_WINDOWS_UNICODE_BMP,
                        NameRecord.LANGUAGE_WINDOWS_EN_US);
        if (nameWin != null)
        {
            return nameWin;
        }

        // Macintosh, Roman, English
        return getName(nameId,
                        NameRecord.PLATFORM_MACINTOSH,
                        NameRecord.ENCODING_MACINTOSH_ROMAN,
                        NameRecord.LANGUAGE_MACINTOSH_ENGLISH);
    }

    /**
     * Returns a name from the table, or null it it does not exist.
     *
     * @param nameId Name ID from NameRecord constants.
     * @param platformId Platform ID from NameRecord constants.
     * @param encodingId Platform Encoding ID from NameRecord constants.
     * @param languageId Language ID from NameRecord constants.
     * @return name, or null
     */
    public String getName(int nameId, int platformId, int encodingId, int languageId)
    {
        Map<Integer, Map<Integer, Map<Integer, String>>> platforms = lookupTable.get(nameId);
        if (platforms == null)
        {
            return null;
        }
        Map<Integer, Map<Integer, String>> encodings = platforms.get(platformId);
        if (encodings == null)
        {
            return null;
        }
        Map<Integer, String> languages = encodings.get(encodingId);
        if (languages == null)
        {
            return null;
        }
        return languages.get(languageId);
    }

    /**
     * This will get the name records for this naming table.
     *
     * @return A list of NameRecord objects.
     */
    public List<NameRecord> getNameRecords()
    {
        return nameRecords;
    }

    /**
     * Returns the font family name, in English.
     *
     * @return the font family name, in English
     */
    public String getFontFamily()
    {
        return fontFamily;
    }

    /**
     * Returns the font sub family name, in English.
     *
     * @return the font sub family name, in English
     */
    public String getFontSubFamily()
    {
        return fontSubFamily;
    }

    /**
     * Returns the PostScript name.
     *
     * @return the PostScript name
     */
    public String getPostScriptName()
    {
        return psName;
    }
}
