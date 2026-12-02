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

import java.util.HashMap;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Detects text that is drawn more than once at (almost) the same position, e.g. Word paints the
 * same character several times with a small offset to make it look bold.
 * <p>
 * The positions of all text seen so far are kept per Unicode string, sorted by x and y, so that
 * each lookup is a range query and not a scan of all earlier positions. Positions are page
 * coordinates, so call {@link #clear()} before processing a new page.
 */
final class OverlappingTextFilter
{
    private final Map<String, TreeMap<Float, TreeSet<Float>>> characterListMapping = new HashMap<String, TreeMap<Float, TreeSet<Float>>>();

    /**
     * Decides whether the given text is kept. Text is rejected if identical text was accepted
     * earlier at about the same position. Accepted text is recorded, so that later duplicates of
     * it are rejected.
     *
     * @param text the text to check.
     * @return true if the text is kept, false if it duplicates earlier text and should be
     * suppressed.
     */
    boolean accept(TextPosition text)
    {
        String textCharacter = text.getUnicode();
        if (textCharacter == null || textCharacter.isEmpty())
        {
            // no text to compare, and the tolerance below would divide by zero
            return true;
        }
        float textX = text.getX();
        float textY = text.getY();
        TreeMap<Float, TreeSet<Float>> sameTextCharacters = characterListMapping.get(textCharacter);
        if (sameTextCharacters == null)
        {
            sameTextCharacters = new TreeMap<Float, TreeSet<Float>>();
            characterListMapping.put(textCharacter, sameTextCharacters);
        }
        // text counts as overlapping if it is within a third of the average character width
        float tolerance = text.getWidth() / textCharacter.length() / 3.0f;

        SortedMap<Float, TreeSet<Float>> xMatches = sameTextCharacters.subMap(textX - tolerance,
                textX + tolerance);
        for (TreeSet<Float> xMatch : xMatches.values())
        {
            if (!xMatch.subSet(textY - tolerance, textY + tolerance).isEmpty())
            {
                return false;
            }
        }
        TreeSet<Float> ySet = sameTextCharacters.get(textX);
        if (ySet == null)
        {
            ySet = new TreeSet<Float>();
            sameTextCharacters.put(textX, ySet);
        }
        ySet.add(textY);
        return true;
    }

    /**
     * Forgets all text positions seen so far.
     */
    void clear()
    {
        characterListMapping.clear();
    }
}
