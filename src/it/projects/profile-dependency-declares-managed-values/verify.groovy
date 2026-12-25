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

def profiles = new XmlSlurper().parse(new File(basedir, 'target/.flattened-pom.xml')).profiles.profile

def declared = profiles.find { it.id.text() == 'declared' }.dependencies.dependency
assert '1.1' == declared.version.text()
assert 'runtime' == declared.scope.text()
assert 'true' != declared.optional.text()

def managed = profiles.find { it.id.text() == 'managed' }.dependencies.dependency
assert '1.2' == managed.version.text()
assert 'provided' == managed.scope.text()
// Maven does not manage the optional flag
assert 'true' != managed.optional.text()

// the property exists only in the profile, which is not active in this build
def unresolved = profiles.find { it.id.text() == 'unresolved' }.dependencies.dependency
assert '1.2' == unresolved.version.text()
assert 'provided' == unresolved.scope.text()
