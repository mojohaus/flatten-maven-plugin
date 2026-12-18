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

File originalPom = new File(basedir, 'pom.xml')
assert originalPom.exists()

def originalProject = new XmlSlurper().parse(originalPom)
assert 0 == originalProject.dependencies.size()
assert 1 == originalProject.profiles.size()
assert 1 == originalProject.profiles.profile.size()

File flattendPom = new File(basedir, 'target/.flattened-pom.xml')
assert flattendPom.exists()

def flattendProject = new XmlSlurper().parse(flattendPom)
assert 0 == flattendProject.dependencies.size()
// https://github.com/mojohaus/flatten-maven-plugin/issues/14: the JDK profile of the parent from the repository is kept
assert 1 == flattendProject.profiles.size()
assert ['myprofile', 'parentprofile'] == flattendProject.profiles.profile.collect { it.id.text() }
def parentProfile = flattendProject.profiles.profile.find { it.id.text() == 'parentprofile' }
assert '1.3' == parentProfile.activation.jdk.text()
assert 'dep' == parentProfile.dependencies.dependency.artifactId.text()
