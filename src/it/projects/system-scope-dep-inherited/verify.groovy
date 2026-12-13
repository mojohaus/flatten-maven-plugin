import groovy.xml.XmlSlurper

def flattened = new XmlSlurper().parse(new File(basedir, 'child/target/.flattened-pom.xml'))
def tools = flattened.dependencies.dependency.find { it.artifactId.text() == 'tools' }
assert tools.scope.text() == 'system'
// the parent's dependencies set the path, the child's dependencyManagement does not override it
assert tools.systemPath.text() == '${java.home}/../lib/tools.jar'
