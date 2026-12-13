import groovy.xml.XmlSlurper

def flattened = new XmlSlurper().parse(new File(basedir, 'target/.flattened-pom.xml'))
def tools = flattened.dependencies.dependency.find { it.artifactId.text() == 'tools' }
assert tools.scope.text() == 'system'
assert tools.systemPath.text().replace('\\', '/').endsWith('/lib/tools.jar')
