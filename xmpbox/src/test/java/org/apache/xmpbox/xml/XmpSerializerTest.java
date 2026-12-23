/*****************************************************************************
 *
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 *
 ****************************************************************************/

package org.apache.xmpbox.xml;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import javax.xml.parsers.DocumentBuilderFactory;

import org.apache.xmpbox.XMPMetadata;
import org.apache.xmpbox.XmpConstants;
import org.apache.xmpbox.schema.XMPMediaManagementSchema;
import org.apache.xmpbox.type.ArrayProperty;
import org.apache.xmpbox.type.Cardinality;
import org.apache.xmpbox.type.ResourceEventType;
import org.apache.xmpbox.type.ResourceRefType;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

class XmpSerializerTest
{
    private final XMPMetadata metadata = XMPMetadata.createXMPMetadata();
    private final XMPMediaManagementSchema schema = metadata.createAndAddXMPMediaManagementSchema();

    @Test
    void serializesStructuredProperty() throws Exception
    {
        ResourceRefType reference = new ResourceRefType(metadata);
        schema.addNamespace(reference.getNamespace(), reference.getPrefix());
        reference.setPropertyName(XMPMediaManagementSchema.DERIVED_FROM);
        reference.setInstanceID("uuid:1");
        schema.setDerivedFromProperty(reference);

        Element property = serializedProperty(XMPMediaManagementSchema.DERIVED_FROM);
        assertEquals("Resource", property.getAttributeNS(XmpConstants.RDF_NAMESPACE, "parseType"));
        Element id = onlyChild(property, reference.getNamespace(), "instanceID");
        assertEquals("uuid:1", id.getTextContent());
    }

    @Test
    void serializesStructuredArrayItem() throws Exception
    {
        ArrayProperty history = metadata.getTypeMapping().createArrayProperty(schema.getNamespace(),
                schema.getPrefix(), XMPMediaManagementSchema.HISTORY, Cardinality.Seq);
        ResourceEventType event = new ResourceEventType(metadata);
        schema.addNamespace(event.getNamespace(), event.getPrefix());
        event.setAction("saved");
        history.addProperty(event);
        schema.addProperty(history);

        Element property = serializedProperty(XMPMediaManagementSchema.HISTORY);
        Element seq = onlyChild(property, XmpConstants.RDF_NAMESPACE, "Seq");
        Element item = onlyChild(seq, XmpConstants.RDF_NAMESPACE, "li");
        assertEquals("Resource", item.getAttributeNS(XmpConstants.RDF_NAMESPACE, "parseType"));
        Element action = onlyChild(item, event.getNamespace(), "action");
        assertEquals("saved", action.getTextContent());
    }

    private Element serializedProperty(String name) throws Exception
    {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        new XmpSerializer().serialize(metadata, output, true);
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        Document doc = factory.newDocumentBuilder().parse(new ByteArrayInputStream(output.toByteArray()));
        Element description = (Element) doc.getElementsByTagNameNS(XmpConstants.RDF_NAMESPACE, "Description").item(0);
        assertNotNull(description);
        return onlyChild(description, schema.getNamespace(), name);
    }

    private static Element onlyChild(Element parent, String namespace, String name) throws XmpParsingException
    {
        Element child = DomHelper.getUniqueElementChild(parent);
        assertNotNull(child);
        assertEquals(namespace, child.getNamespaceURI());
        assertEquals(name, child.getLocalName());
        return child;
    }
}
