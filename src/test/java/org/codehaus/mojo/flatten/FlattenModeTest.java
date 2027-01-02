package org.codehaus.mojo.flatten;

/*
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FlattenModeTest {

    @Test
    void byPackagingKeepsParentPomsAndMinimisesArtifacts() {
        assertEquals(FlattenMode.resolveCiFriendliesOnly, FlattenMode.forPackaging("pom"));
        assertEquals(FlattenMode.defaults, FlattenMode.forPackaging("jar"));
        assertEquals(FlattenMode.defaults, FlattenMode.forPackaging("maven-plugin"));
    }

    @Test
    void standaloneBomKeepsOnlyDependencyManagement() {
        FlattenDescriptor descriptor = FlattenMode.standaloneBom.getDescriptor();

        assertEquals(ElementHandling.remove, descriptor.getParent());
        assertEquals(ElementHandling.interpolate, descriptor.getDependencyManagement());
        assertEquals(ElementHandling.remove, descriptor.getBuild());
        assertEquals(ElementHandling.remove, descriptor.getProperties());
        assertEquals(ElementHandling.remove, descriptor.getDependencies());
        assertEquals(ElementHandling.remove, descriptor.getRepositories());
        assertEquals(ElementHandling.remove, descriptor.getPluginManagement());
        assertEquals(ElementHandling.remove, descriptor.getProfiles());
    }
}
