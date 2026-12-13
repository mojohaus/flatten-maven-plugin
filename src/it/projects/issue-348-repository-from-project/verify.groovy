
import groovy.xml.XmlSlurper

File flattendPom = new File(basedir, 'target/.flattened-pom.xml')
assert flattendPom.exists()

def flattendProject = new XmlSlurper().parse(flattendPom)
assert 1 == flattendProject.repositories.size()

assert 1 == flattendProject.dependencies.size()
assert 'dep' == flattendProject.dependencies.dependency.artifactId.text()
assert '1.1' == flattendProject.dependencies.dependency.version.text()
