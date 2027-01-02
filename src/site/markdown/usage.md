# Usage

Simply add the plugin to the build section of your top-level POM as following.

```xml
<build>
  <plugins>
    ...
    <plugin>
      <groupId>org.codehaus.mojo</groupId>
      <artifactId>flatten-maven-plugin</artifactId>
      <version><!-- latest release --></version>
      <configuration>
      </configuration>
      <executions>
        <!-- enable flattening -->
        <execution>
          <id>flatten</id>
          <phase>process-resources</phase>
          <goals>
            <goal>flatten</goal>
          </goals>
        </execution>
      </executions>
    </plugin>
  </plugins>
</build>
```

NOTICE
------

The flattened POM is written to the build directory (`target/.flattened-pom.xml`), so `mvn clean` removes it. Versions before 1.10.0 wrote it next to the `pom.xml`; after an upgrade, delete that leftover file once. To keep the old location, set the parameter `outputDirectory` to the project base directory and bind the goal [flatten:clean](clean-mojo.html) to remove the file.

The generated flattened POM will be set as POM file to the current project only for projects with packaging other than `pom`. You may want to also do this for `pom` packaging projects by setting the parameter `updatePomFile` to `true`.

If `flattenMode` is set to `bom`, `standaloneBom` or `resolveCiFriendliesOnly`, or to `byPackaging` on a `pom` packaging project, the generated flattened POM will be set as a project POM file also for `pom` packaging.

Setting generated flattened POM as a project POM file will allow to install/deploy the generated POM instead of actual project POM file.

Keep developer information
--------------------------

If you want to keep additional development information in your POM you can configure predefined modes via the `flattenMode` parameter. For typical open-source-projects you can choose "oss". To keep all additional POM elements and flatten only to a bare minimum use "resolveCiFriendliesOnly". Here is an example configuration:

```xml
<configuration>
  <flattenMode>resolveCiFriendliesOnly</flattenMode>
</configuration>
```

Choose the mode by packaging
----------------------------

A shared parent often has two kinds of descendants. Parent POMs must keep the build and management their own children inherit, which calls for "resolveCiFriendliesOnly". Artifacts such as jars are better served by a minimal consumer POM, which "defaults" produces. The mode "byPackaging" picks per project: "resolveCiFriendliesOnly" for `pom` packaging and "defaults" for every other packaging. Configured once in the shared parent, it spares each descendant from overriding the mode.

```xml
<configuration>
  <flattenMode>byPackaging</flattenMode>
</configuration>
```

As with "resolveCiFriendliesOnly", a `pom` packaging project then installs and deploys its flattened POM without setting `updatePomFile`.

Publish a BOM that inherits a parent for its build only
-------------------------------------------------------

A BOM can inherit a shared parent's plugin management and flatten configuration without publishing that parent, because an importer takes the imported POM's whole effective `dependencyManagement`, inherited entries included. The mode "standaloneBom" publishes the `dependencyManagement` declared by the BOM and, when `flattenRelativePathParent` is enabled, the `dependencyManagement` inherited from collapsed local parents, with `${revision}` resolved. It excludes `dependencyManagement` inherited only from external parents, and removes the parent, build, plugin management, properties, dependencies, repositories and profiles. It requires `pom` packaging.

What is published:

|                                       Source                                       |     Published     |
|------------------------------------------------------------------------------------|-------------------|
| The BOM's own `dependencyManagement`                                               | yes               |
| `dependencyManagement` of local parents collapsed by `flattenRelativePathParent`   | yes               |
| `dependencyManagement` inherited from an external parent                           | no                |
| An import-scoped entry                                                             | kept as an import |
| Parent, build, plugin management, properties, dependencies, repositories, profiles | no                |

By default, the local parent chain defines which inherited entries the BOM publishes. A kept import still brings its own management to an importer. `flattenRelativePathParent` collapses local parent management while leaving the parent reference absent. A `pomElements` entry that changes the handling of one of the elements above fails the build.

```xml
<configuration>
  <flattenMode>standaloneBom</flattenMode>
</configuration>
```

As with "resolveCiFriendliesOnly", the flattened POM becomes the project's POM file without setting `updatePomFile`. Maven 3 installs and deploys that file; Maven 4 publishes the POMs it builds itself, so there the flattened BOM is generated but not necessarily the one installed. The [Standalone BOM example](examples/example-standalone-bom.html) shows the local parent, the BOM, the published POM and an importing consumer.

Limit BOM management to reactor artifacts
-----------------------------------------

Set `reactorArtifactsOnly` with `standaloneBom` when release lines share a parent that manages different sets of modules. The filter keeps BOM imports and managed entries whose groupId and artifactId match a project in the full reactor, including projects omitted by `-pl`. It excludes projects with either `maven.install.skip` or `maven.deploy.skip` set to `true` in their project properties. Skip settings in the install or deploy plugin's configuration are ignored.

```xml
<configuration>
  <flattenMode>standaloneBom</flattenMode>
  <flattenRelativePathParent>true</flattenRelativePathParent>
  <reactorArtifactsOnly>true</reactorArtifactsOnly>
</configuration>
```
