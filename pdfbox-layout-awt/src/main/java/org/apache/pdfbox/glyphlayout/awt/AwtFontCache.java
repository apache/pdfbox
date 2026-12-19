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

package org.apache.pdfbox.glyphlayout.awt;

import java.awt.Font;
import java.lang.ref.SoftReference;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Font cache for AWT fonts
 * <p>
 * java.awt.Font.createFont() creates a temporary file for each call. These files are not
 * purged, as long as the JVM is running. For long-running processes it is important to
 * limit the number of these files. This can be achieved with this cache.
 *
 * @see org.apache.pdfbox.pdmodel.font.FontCache
 * @author Volker Kunert
 */
public class AwtFontCache
{
    private static final AwtFontCache awtFontCache = new AwtFontCache();
    private final Map<String, SoftReference<Font>> cache = new ConcurrentHashMap<>();

    /**
     * Forbid construction
     */
    private AwtFontCache()
    {
    }

    /**
     * Get the cache instance
     *
     * @return the instance of the cache
     */
    public static AwtFontCache getInstance()
    {
        return awtFontCache;
    }

    /**
     * Insert a font into the cache
     */
    public void put(String key, Font font)
    {
        cache.put(key, new SoftReference<>(font));
    }

    /**
     * Get a font from the cache
     * @return the font or null
     */
    public Font get(String key)
    {
        SoftReference<Font> reference = cache.get(key);
        return reference != null ? reference.get() : null;
    }
}
