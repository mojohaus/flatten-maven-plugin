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

def root = new XmlSlurper().parse(new File(basedir, 'target/.flattened-pom.xml'))
assert 'parent-depMngt' == root.parent.artifactId.text()
assert '2' == root.parent.version.text()

def child = new XmlSlurper().parse(new File(basedir, 'child/target/.flattened-pom.xml'))
assert 1 == child.parent.size()
assert 'parent-depMngt' == child.parent.artifactId.text()
assert '2' == child.parent.version.text()
assert 1 == child.parent.relativePath.size()
assert '' == child.parent.relativePath.text()

// The local parent's dependencyManagement uses a property that only the ModelProcessor adds to that parent.
def ciFriendly = new XmlSlurper().parse(new File(basedir, 'ci-friendly-child/target/.flattened-pom.xml'))
assert 'managed-by-the-local-parent' == ciFriendly.dependencyManagement.dependencies.dependency.artifactId.text()
assert '3' == ciFriendly.properties.'it.managed.version'.text()

def bom = new XmlSlurper().parse(new File(basedir, 'bom/target/.flattened-pom.xml'))
def managed = bom.dependencyManagement.dependencies.dependency.find { it.artifactId.text() == 'managed-by-the-local-parent' }
assert '3' == managed.version.text()
