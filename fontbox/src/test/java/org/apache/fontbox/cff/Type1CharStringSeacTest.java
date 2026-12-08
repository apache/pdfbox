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
package org.apache.fontbox.cff;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.geom.GeneralPath;
import java.awt.geom.PathIterator;
import java.awt.geom.Rectangle2D;
import java.io.IOException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.apache.fontbox.type1.Type1CharStringReader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * Tests for the SEAC (Standard Encoding Accented Character) command in Type 1 charstrings,
 * in particular that nested SEAC glyphs are rejected (PDFBOX-6377).
 *
 * @author Claude Sonnet 5.5
 */
class Type1CharStringSeacTest
{
    private static final String FONT_NAME = "SeacTestFont";

    // Type 1 charstring commands
    private static final CharStringCommand RLINETO = CharStringCommand.getInstance(5);
    private static final CharStringCommand CLOSEPATH = CharStringCommand.getInstance(9);
    private static final CharStringCommand SEAC = CharStringCommand.getInstance(12, 6);
    private static final CharStringCommand HSBW = CharStringCommand.getInstance(13);
    private static final CharStringCommand ENDCHAR = CharStringCommand.getInstance(14);
    private static final CharStringCommand RMOVETO = CharStringCommand.getInstance(21);

    // StandardEncoding codes
    private static final int CODE_A = 65; // "A"
    private static final int CODE_B = 66; // "B"
    private static final int CODE_ACUTE = 194; // "acute"

    // accent offset used in all SEAC calls
    private static final int ADX = 200;
    private static final int ADY = 300;

    /**
     * Simple Type1CharStringReader backed by a map; glyphs are registered after creation
     * because each Type1CharString needs a reference to its reader.
     */
    private static class MapReader implements Type1CharStringReader
    {
        private final Map<String, Type1CharString> glyphs = new HashMap<>();

        void put(Type1CharString glyph)
        {
            glyphs.put(glyph.getName(), glyph);
        }

        @Override
        public Type1CharString getType1CharString(String name) throws IOException
        {
            Type1CharString glyph = glyphs.get(name);
            if (glyph == null)
            {
                throw new IOException("glyph " + name + " not found");
            }
            return glyph;
        }
    }

    /**
     * Type1CharString which counts how often its path was requested, to make sure that the
     * outline of a nested SEAC glyph is never used.
     */
    private static class CountingCharString extends Type1CharString
    {
        private int getPathCount = 0;

        CountingCharString(Type1CharStringReader font, String glyphName, List<Object> sequence)
        {
            super(font, FONT_NAME, glyphName, sequence);
        }

        @Override
        public GeneralPath getPath()
        {
            getPathCount++;
            return super.getPath();
        }

        int getPathCount()
        {
            return getPathCount;
        }
    }

    private static List<Object> seq(Object... items)
    {
        return Arrays.asList(items);
    }

    /**
     * A closed square with the given edge length, starting at the left side bearing.
     */
    private static List<Object> square(int size)
    {
        return seq(0, 500, HSBW,
                0, 0, RMOVETO,
                size, 0, RLINETO,
                0, size, RLINETO,
                -size, 0, RLINETO,
                CLOSEPATH,
                ENDCHAR);
    }

    /**
     * A glyph consisting only of a SEAC command, combining base and accent.
     */
    private static List<Object> seac(int baseCode, int accentCode)
    {
        return seq(0, 500, HSBW,
                0, ADX, ADY, baseCode, accentCode, SEAC,
                ENDCHAR);
    }

    private static int countSubpaths(GeneralPath path)
    {
        int count = 0;
        PathIterator it = path.getPathIterator(null);
        float[] coords = new float[6];
        while (!it.isDone())
        {
            if (it.currentSegment(coords) == PathIterator.SEG_CLOSE)
            {
                count++;
            }
            it.next();
        }
        return count;
    }

    private static void assertBounds(Rectangle2D expected, Rectangle2D actual)
    {
        assertEquals(expected.getMinX(), actual.getMinX(), 0.001, "minX");
        assertEquals(expected.getMinY(), actual.getMinY(), 0.001, "minY");
        assertEquals(expected.getMaxX(), actual.getMaxX(), 0.001, "maxX");
        assertEquals(expected.getMaxY(), actual.getMaxY(), 0.001, "maxY");
    }

    /**
     * Sanity check: a regular (non nested) SEAC glyph combines base and accent.
     */
    @Test
    void testValidSeac()
    {
        MapReader reader = new MapReader();
        CountingCharString base = new CountingCharString(reader, "A", square(100));
        CountingCharString accent = new CountingCharString(reader, "acute", square(10));
        Type1CharString aacute = new Type1CharString(reader, FONT_NAME, "Aacute",
                seac(CODE_A, CODE_ACUTE));
        reader.put(base);
        reader.put(accent);
        reader.put(aacute);

        GeneralPath path = aacute.getPath();

        assertEquals(2, countSubpaths(path));
        assertBounds(new Rectangle2D.Double(0, 0, ADX + 10, ADY + 10), path.getBounds2D());
        assertEquals(500, aacute.getWidth());
        assertEquals(1, base.getPathCount());
        assertEquals(1, accent.getPathCount());
    }

    /**
     * The base glyph contains a SEAC command itself: it must be ignored, the accent is
     * still rendered.
     */
    @Test
    void testNestedSeacInBase()
    {
        MapReader reader = new MapReader();
        CountingCharString b = new CountingCharString(reader, "B", square(50));
        // "A" is itself an accented glyph -> not allowed as SEAC base
        CountingCharString nestedBase = new CountingCharString(reader, "A",
                seac(CODE_B, CODE_ACUTE));
        CountingCharString accent = new CountingCharString(reader, "acute", square(10));
        Type1CharString aacute = new Type1CharString(reader, FONT_NAME, "Aacute",
                seac(CODE_A, CODE_ACUTE));
        reader.put(b);
        reader.put(nestedBase);
        reader.put(accent);
        reader.put(aacute);

        GeneralPath path = aacute.getPath();

        // only the accent is in the path
        assertEquals(1, countSubpaths(path));
        assertBounds(new Rectangle2D.Double(ADX, ADY, 10, 10), path.getBounds2D());
        // the nested glyph was neither rendered nor did it pull in its own components
        assertEquals(0, nestedBase.getPathCount());
        assertEquals(0, b.getPathCount());
        assertEquals(1, accent.getPathCount());
    }

    /**
     * The accent glyph contains a SEAC command itself: it must be ignored, the base is
     * still rendered.
     */
    @Test
    void testNestedSeacInAccent()
    {
        MapReader reader = new MapReader();
        CountingCharString base = new CountingCharString(reader, "A", square(100));
        CountingCharString b = new CountingCharString(reader, "B", square(50));
        // "acute" is itself an accented glyph -> not allowed as SEAC accent
        CountingCharString nestedAccent = new CountingCharString(reader, "acute",
                seac(CODE_B, CODE_B));
        Type1CharString aacute = new Type1CharString(reader, FONT_NAME, "Aacute",
                seac(CODE_A, CODE_ACUTE));
        reader.put(base);
        reader.put(b);
        reader.put(nestedAccent);
        reader.put(aacute);

        GeneralPath path = aacute.getPath();

        // only the base is in the path
        assertEquals(1, countSubpaths(path));
        assertBounds(new Rectangle2D.Double(0, 0, 100, 100), path.getBounds2D());
        assertEquals(1, base.getPathCount());
        assertEquals(0, nestedAccent.getPathCount());
        assertEquals(0, b.getPathCount());
    }

    /**
     * Base and accent both contain SEAC commands: the result is an empty path, but no
     * exception is thrown and the width is still available.
     */
    @Test
    void testNestedSeacInBaseAndAccent()
    {
        MapReader reader = new MapReader();
        CountingCharString b = new CountingCharString(reader, "B", square(50));
        CountingCharString nestedBase = new CountingCharString(reader, "A",
                seac(CODE_B, CODE_B));
        CountingCharString nestedAccent = new CountingCharString(reader, "acute",
                seac(CODE_B, CODE_B));
        Type1CharString aacute = new Type1CharString(reader, FONT_NAME, "Aacute",
                seac(CODE_A, CODE_ACUTE));
        reader.put(b);
        reader.put(nestedBase);
        reader.put(nestedAccent);
        reader.put(aacute);

        GeneralPath path = aacute.getPath();

        assertTrue(path.getPathIterator(null).isDone(), "path should be empty");
        assertEquals(500, aacute.getWidth());
        assertEquals(0, nestedBase.getPathCount());
        assertEquals(0, nestedAccent.getPathCount());
        assertEquals(0, b.getPathCount());
    }

    /**
     * A glyph that uses itself as SEAC base must not recurse.
     */
    @Test
    @Timeout(value = 5, unit = TimeUnit.SECONDS)
    void testSeacReferencingItself()
    {
        MapReader reader = new MapReader();
        // "A" = seac(A, acute)
        CountingCharString selfRef = new CountingCharString(reader, "A",
                seac(CODE_A, CODE_ACUTE));
        CountingCharString accent = new CountingCharString(reader, "acute", square(10));
        reader.put(selfRef);
        reader.put(accent);

        GeneralPath path = selfRef.getPath();

        // only the accent is in the path, the glyph itself is not appended
        assertEquals(1, countSubpaths(path));
        assertBounds(new Rectangle2D.Double(ADX, ADY, 10, 10), path.getBounds2D());
        // only the call from this test
        assertEquals(1, selfRef.getPathCount());
    }

    /**
     * Two glyphs which use each other as SEAC base must not recurse.
     */
    @Test
    @Timeout(value = 5, unit = TimeUnit.SECONDS)
    void testSeacCycle()
    {
        MapReader reader = new MapReader();
        CountingCharString a = new CountingCharString(reader, "A", seac(CODE_B, CODE_ACUTE));
        CountingCharString b = new CountingCharString(reader, "B", seac(CODE_A, CODE_ACUTE));
        CountingCharString accent = new CountingCharString(reader, "acute", square(10));
        reader.put(a);
        reader.put(b);
        reader.put(accent);

        GeneralPath pathA = a.getPath();
        GeneralPath pathB = b.getPath();

        assertEquals(1, countSubpaths(pathA));
        assertEquals(1, countSubpaths(pathB));
        assertBounds(new Rectangle2D.Double(ADX, ADY, 10, 10), pathA.getBounds2D());
        assertBounds(new Rectangle2D.Double(ADX, ADY, 10, 10), pathB.getBounds2D());
        // each glyph was only rendered by the direct call from this test
        assertEquals(1, a.getPathCount());
        assertEquals(1, b.getPathCount());
    }
}