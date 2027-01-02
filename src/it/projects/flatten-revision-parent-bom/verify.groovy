import groovy.xml.XmlSlurper

File bomPom = new File( basedir, 'bom/target/.flattened-pom.xml' )
assert bomPom.exists()

def bom = new XmlSlurper().parse( bomPom )
// Pins the whole published POM. Without a custom model processor, Maven's CI-friendly
// interpolation alone must not change what defaults mode publishes (F2 regression).
assert 0 == bom.parent.size()
assert !bomPom.text.contains( '${' )
assert 'org.codehaus.mojo.flatten.its:revision-bom:1.2.3.4:pom' ==
        "${bom.groupId}:${bom.artifactId}:${bom.version}:${bom.packaging}".toString()
['build', 'properties', 'dependencies', 'repositories', 'profiles'].each {
    assert bom."$it".isEmpty() : "published BOM must not contain <$it>"
}
def managed = bom.dependencyManagement.dependencies.dependency.collect {
    "${it.groupId}:${it.artifactId}:${it.version}".toString()
}
assert managed == ['org.codehaus.mojo.flatten.its:managed-lib:1.2.3.4'] : managed
