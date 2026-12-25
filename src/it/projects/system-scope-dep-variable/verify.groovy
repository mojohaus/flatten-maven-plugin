import groovy.xml.XmlSlurper

def flattened = new XmlSlurper().parse(new File(basedir, 'target/.flattened-pom.xml'))
def tools = flattened.dependencies.dependency.find { it.artifactId.text() == 'tools' }
assert tools.scope.text() == 'system'
// ${java.home} is resolved by each consumer, so the expression stays
assert tools.systemPath.text() == '${java.home}/../lib/tools.jar'

// the same holds for a path that comes from dependencyManagement
def managed = flattened.dependencies.dependency.find { it.artifactId.text() == 'tools-managed' }
assert managed.scope.text() == 'system'
assert managed.systemPath.text() == '${java.home}/../lib/tools.jar'

// the flattened POM drops the properties, so a path built from one is resolved
def fromProperty = flattened.dependencies.dependency.find { it.artifactId.text() == 'tools-from-property' }
assert fromProperty.scope.text() == 'system'
assert !fromProperty.systemPath.text().contains('${')
assert fromProperty.systemPath.text().replace('\\', '/').endsWith('/lib/tools.jar')

// a system property of the Maven launcher does not exist for the consumer, so it is resolved
def fromLauncher = flattened.dependencies.dependency.find { it.artifactId.text() == 'tools-from-launcher' }
assert !fromLauncher.systemPath.text().contains('${')
assert fromLauncher.systemPath.text().replace('\\', '/').endsWith('/lib/tools.jar')

// an artifactId built from a property must not lend its path to another dependency
def first = flattened.dependencies.dependency.find { it.artifactId.text() == 'a' }
assert first.systemPath.text() == '${java.home}/lib/a.jar'
def second = flattened.dependencies.dependency.find { it.artifactId.text() == 'b' }
assert second.systemPath.text() == '${java.home}/lib/b.jar'
