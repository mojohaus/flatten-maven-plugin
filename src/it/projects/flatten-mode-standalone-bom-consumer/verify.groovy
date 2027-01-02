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

// The published BOM: its own and the local parent's management, the import kept, nothing from the external parent.
def bom = new XmlSlurper().parse( new File( basedir, 'target/.flattened-pom.xml' ) )
['parent', 'build', 'properties', 'dependencies', 'repositories'].each {
    assert bom."$it".isEmpty() : "published BOM must not contain <$it>"
}
assert !new File( basedir, 'target/.flattened-pom.xml' ).text.contains( '${' )
def managed = bom.dependencyManagement.dependencies.dependency.collect {
    "${it.artifactId}:${it.version}:${it.scope}".toString()
}
assert managed as Set == ['managed-by-the-bom:1.2.3.4:', 'from-local-parent:5.6.7:', 'standalone-bom-imported:1:import'] as Set : managed

// What an importer of the installed BOM receives.
def consumer = new XmlSlurper().parse( new File( basedir, 'consumer/target/.flattened-pom.xml' ) )
def received = consumer.dependencyManagement.dependencies.dependency.collect {
    "${it.artifactId}:${it.version}".toString()
}
assert received as Set == ['managed-by-the-bom:1.2.3.4', 'from-local-parent:5.6.7', 'from-imported-bom:7'] as Set : received
true
