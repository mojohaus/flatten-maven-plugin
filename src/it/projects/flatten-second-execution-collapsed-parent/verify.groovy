/*
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */
import groovy.xml.XmlSlurper

// The first execution's clean POM has no dependencyManagement, so these entries come from the source POM's chain.
def bom = new XmlSlurper().parse( new File( basedir, 'target/second/.flattened-pom.xml' ) )
assert bom.parent.isEmpty()
def managed = bom.dependencyManagement.dependencies.dependency.collect {
    "${it.artifactId}:${it.version}".toString()
}
assert managed.size() == 2 : managed
assert managed as Set == ['managed-by-the-bom:1.2.3.4', 'from-local-parent:5.6.7'] as Set : managed
true
