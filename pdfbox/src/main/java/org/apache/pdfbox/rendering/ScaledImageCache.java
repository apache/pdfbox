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

import java.awt.Image;
import java.awt.image.BufferedImage;
import java.awt.image.ColorModel;
import java.awt.image.ImageConsumer;
import java.awt.image.ImageProducer;
import java.io.IOException;
import java.lang.ref.Reference;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.SoftReference;
import java.util.Hashtable;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

import org.apache.pdfbox.cos.COSStream;
import org.apache.pdfbox.pdmodel.graphics.color.PDColorSpace;
import org.apache.pdfbox.pdmodel.graphics.image.PDImage;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;

/**
 * Caches downscaled versions of image XObjects so that an image drawn at the same device size on
 * several pages is scaled only once. The scaling is done by
 * {@link PDFRenderer#getScaledImage(PDImage, BufferedImage, int, int)} and the pixels of its result
 * are cached, so the rendering result does not change.
 *
 * The key contains the decoded image size and the target size, so rendering at a different
 * resolution or with subsampling only results in a cache miss. Entries are held by soft references
 * and the total size is bounded; the least recently used entries are evicted first.
 *
 * This class is not thread safe, like {@link PDFRenderer}.
 */
final class ScaledImageCache
{
    private final long maxBytes;
    private long currentBytes;
    private final LinkedHashMap<Key, Entry> entries = new LinkedHashMap<>(16, 0.75f, true);

    // receives the entries whose images were cleared by the garbage collector
    private final ReferenceQueue<BufferedImage> clearedEntries = new ReferenceQueue<>();

    ScaledImageCache(long maxBytes)
    {
        this.maxBytes = maxBytes;
    }

    /**
     * Returns the downscaled image from the cache, or gets it from
     * {@link PDFRenderer#getScaledImage(PDImage, BufferedImage, int, int)} and caches it.
     *
     * @param renderer the renderer that does the scaling
     * @param pdImage the image XObject, its stream is compared by identity
     * @param image the decoded image as passed to drawBufferedImage
     * @param width target width
     * @param height target height
     * @return the scaled image
     * @throws IOException if the color space of the image can't be read
     */
    Image getScaledImage(PDFRenderer renderer, PDImageXObject pdImage, BufferedImage image,
            int width, int height) throws IOException
    {
        // The color space is part of the key because the same stream can be read with different
        // resources, e.g. a device color space replaced by a page default color space.
        Key key = new Key(pdImage.getCOSObject(), pdImage.getColorSpace(), image.getWidth(),
                image.getHeight(), width, height);
        removeCleared();
        Entry ref = entries.get(key);
        BufferedImage cached = ref != null ? ref.get() : null;
        if (cached != null)
        {
            return cached;
        }
        if (ref != null)
        {
            remove(key);
        }
        Image scaled = renderer.getScaledImage(pdImage, image, width, height);
        BufferedImage toCache = toBufferedImage(scaled, width, height);
        if (toCache == null)
        {
            return scaled;
        }
        long bytes = (long) width * height * 4;
        if (bytes <= maxBytes)
        {
            Entry old = entries.put(key, new Entry(key, toCache, clearedEntries));
            if (old != null)
            {
                currentBytes -= old.key.bytes();
            }
            currentBytes += bytes;
            evict();
        }
        return toCache;
    }

    private void remove(Key key)
    {
        if (entries.remove(key) != null)
        {
            currentBytes -= key.bytes();
        }
    }

    /**
     * Removes the entries whose images were cleared by the garbage collector, so that their size
     * is no longer counted.
     */
    private void removeCleared()
    {
        Reference<? extends BufferedImage> ref;
        while ((ref = clearedEntries.poll()) != null)
        {
            Entry entry = (Entry) ref;
            // the entry may already have been removed or replaced
            if (entries.remove(entry.key, entry))
            {
                currentBytes -= entry.key.bytes();
            }
        }
    }

    /**
     * Removes the least recently used entries while the size is above the limit. The garbage
     * collector may have cleared some images that are not yet in the queue, so the size can be
     * briefly overestimated; this only causes an early eviction, and the queue corrects it later.
     */
    private void evict()
    {
        Iterator<Map.Entry<Key, Entry>> it = entries.entrySet().iterator();
        while (currentBytes > maxBytes && it.hasNext())
        {
            Key key = it.next().getKey();
            it.remove();
            currentBytes -= key.bytes();
        }
    }

    /**
     * Collects the pixels of a scaled image into a BufferedImage. The image returned by
     * {@code getScaledInstance()} is not cached as is, because it keeps a reference to the full
     * size source image. Its pixels are produced synchronously from the source image, so the
     * collected pixels are the same that would be drawn.
     *
     * @return the BufferedImage, or null if the pixels could not be collected completely.
     */
    private static BufferedImage toBufferedImage(Image scaled, int width, int height)
    {
        if (scaled instanceof BufferedImage)
        {
            BufferedImage bim = (BufferedImage) scaled;
            return bim.getWidth() == width && bim.getHeight() == height ? bim : null;
        }
        if ((long) width * height > Integer.MAX_VALUE)
        {
            return null;
        }
        PixelCollector consumer = new PixelCollector(width, height);
        ImageProducer producer = scaled.getSource();
        producer.startProduction(consumer);
        producer.removeConsumer(consumer);
        if (!consumer.complete)
        {
            return null;
        }
        BufferedImage bim = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        bim.getRaster().setDataElements(0, 0, width, height, consumer.pixels);
        return bim;
    }

    /**
     * A soft reference to a cached image that knows its key, so that it can be removed from the
     * map when the garbage collector has cleared it.
     */
    private static final class Entry extends SoftReference<BufferedImage>
    {
        private final Key key;

        Entry(Key key, BufferedImage image, ReferenceQueue<BufferedImage> queue)
        {
            super(image, queue);
            this.key = key;
        }
    }

    private static final class Key
    {
        private final COSStream stream;
        private final PDColorSpace colorSpace;
        private final int sourceWidth;
        private final int sourceHeight;
        private final int width;
        private final int height;

        Key(COSStream stream, PDColorSpace colorSpace, int sourceWidth, int sourceHeight,
                int width, int height)
        {
            this.stream = stream;
            this.colorSpace = colorSpace;
            this.sourceWidth = sourceWidth;
            this.sourceHeight = sourceHeight;
            this.width = width;
            this.height = height;
        }

        long bytes()
        {
            return (long) width * height * 4;
        }

        @Override
        public boolean equals(Object o)
        {
            if (!(o instanceof Key))
            {
                return false;
            }
            Key k = (Key) o;
            return stream == k.stream && colorSpace == k.colorSpace &&
                    sourceWidth == k.sourceWidth &&
                    sourceHeight == k.sourceHeight && width == k.width && height == k.height;
        }

        @Override
        public int hashCode()
        {
            int h = System.identityHashCode(stream);
            h = 31 * h + System.identityHashCode(colorSpace);
            h = 31 * h + sourceWidth;
            h = 31 * h + sourceHeight;
            h = 31 * h + width;
            return 31 * h + height;
        }
    }

    private static final class PixelCollector implements ImageConsumer
    {
        private final int width;
        private final int height;
        private final int[] pixels;
        private boolean sizeOk = true;
        private boolean complete;

        PixelCollector(int width, int height)
        {
            this.width = width;
            this.height = height;
            this.pixels = new int[width * height];
        }

        @Override
        public void setDimensions(int width, int height)
        {
            sizeOk = width == this.width && height == this.height;
        }

        @Override
        public void setProperties(Hashtable<?, ?> props)
        {
        }

        @Override
        public void setColorModel(ColorModel model)
        {
        }

        @Override
        public void setHints(int hintflags)
        {
        }

        @Override
        public void imageComplete(int status)
        {
            complete = sizeOk && (status == STATICIMAGEDONE || status == SINGLEFRAMEDONE);
        }

        @Override
        public void setPixels(int x, int y, int w, int h, ColorModel model, byte[] pixels, int off,
                              int scansize)
        {
            if (!sizeOk)
            {
                return;
            }
            for (int row = 0; row < h; row++)
            {
                for (int col = 0; col < w; col++)
                {
                    this.pixels[(y + row) * width + x + col] =
                            model.getRGB(pixels[off + row * scansize + col] & 0xff);
                }
            }
        }

        @Override
        public void setPixels(int x, int y, int w, int h, ColorModel model, int[] pixels, int off,
                              int scansize)
        {
            if (!sizeOk)
            {
                return;
            }
            boolean isDefault = model == ColorModel.getRGBdefault();
            for (int row = 0; row < h; row++)
            {
                for (int col = 0; col < w; col++)
                {
                    int pixel = pixels[off + row * scansize + col];
                    this.pixels[(y + row) * width + x + col] =
                            isDefault ? pixel : model.getRGB(pixel);
                }
            }
        }
    }
}
