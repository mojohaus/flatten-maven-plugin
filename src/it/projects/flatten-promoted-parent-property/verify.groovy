import groovy.xml.XmlSlurper

def child = new XmlSlurper().parse( new File( basedir, 'child/target/.flattened-pom.xml' ) )
assert 'parent-depMngt' == child.parent.artifactId.text()
assert '2' == child.parent.version.text()
assert '' == child.parent.relativePath.text()
