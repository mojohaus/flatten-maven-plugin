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

File flattenedPom = new File(basedir, 'child/target/.flattened-pom.xml')
assert flattenedPom.exists()
def rawParent = new XmlSlurper().parse(new File(basedir, 'pom.xml'))
def rawChild = new XmlSlurper().parse(new File(basedir, 'child/pom.xml'))
assert '${revision}' == rawParent.version.text()
assert '${revision}' == rawChild.parent.version.text()

def project = new XmlSlurper().parse(flattenedPom)
assert project.parent.isEmpty()
assert '1.2.3.4' == project.version.text()
assert 'from-local-parent' == project.properties.'inherited.parent.property'.text()
