title: Publishing a BOM that inherits a build-only parent

# Publishing a BOM that inherits a build-only parent

A library often keeps the versions of its own modules in one local parent, `common-pom.xml`, which every module inherits. The library's BOM should publish exactly that list. It also inherits the parent, for the build configuration, but an importer must not receive the parent: Maven gives an importer the imported POM's whole effective `dependencyManagement`, inherited entries included, so a published parent would bring everything it and its own parents manage.

```
BUILD TIME                                   INSTALL / DEPLOY

external parent (company-parent)             library-bom
  manages third-party versions                 dependencyManagement:
            ^                                    library-core, library-extras  (from common-pom)
common-pom.xml (local)                           library-adapter               (its own)
  build configuration                          no parent, build, properties,
  manages library-core, library-extras           dependencies, repositories or profiles
            ^
library-bom                                  consumer
  manages library-adapter                      imports library-bom; never sees common-pom
  flattenMode=standaloneBom                    or company-parent
```

The local parent
----------------

```xml
<project>
  <modelVersion>4.0.0</modelVersion>
  <parent>
    <groupId>org.example</groupId>
    <artifactId>company-parent</artifactId>
    <version>7</version>
    <relativePath/>
  </parent>
  <groupId>org.example.library</groupId>
  <artifactId>library-common</artifactId>
  <version>LOCAL</version>
  <packaging>pom</packaging>

  <build>
    <pluginManagement>
      <plugins>
        <plugin>
          <groupId>org.apache.maven.plugins</groupId>
          <artifactId>maven-compiler-plugin</artifactId>
          <configuration>
            <release>21</release>
          </configuration>
        </plugin>
      </plugins>
    </pluginManagement>
  </build>

  <dependencyManagement>
    <dependencies>
      <dependency>
        <groupId>org.example.library</groupId>
        <artifactId>library-core</artifactId>
        <version>${revision}</version>
      </dependency>
      <dependency>
        <groupId>org.example.library</groupId>
        <artifactId>library-extras</artifactId>
        <version>${revision}</version>
      </dependency>
    </dependencies>
  </dependencyManagement>
</project>
```

The BOM
-------

```xml
<project>
  <modelVersion>4.0.0</modelVersion>
  <parent>
    <groupId>org.example.library</groupId>
    <artifactId>library-common</artifactId>
    <version>LOCAL</version>
    <relativePath>../common-pom.xml</relativePath>
  </parent>
  <artifactId>library-bom</artifactId>
  <version>${revision}</version>
  <packaging>pom</packaging>

  <dependencyManagement>
    <dependencies>
      <dependency>
        <groupId>org.example.library</groupId>
        <artifactId>library-adapter</artifactId>
        <version>${revision}</version>
      </dependency>
    </dependencies>
  </dependencyManagement>

  <build>
    <plugins>
      <plugin>
        <groupId>org.codehaus.mojo</groupId>
        <artifactId>flatten-maven-plugin</artifactId>
        <configuration>
          <flattenMode>standaloneBom</flattenMode>
          <flattenRelativePathParent>true</flattenRelativePathParent>
        </configuration>
        <executions>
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
</project>
```

The published BOM, built with `-Drevision=1.4.0`:

```xml
<project>
  <modelVersion>4.0.0</modelVersion>
  <groupId>org.example.library</groupId>
  <artifactId>library-bom</artifactId>
  <version>1.4.0</version>
  <packaging>pom</packaging>
  <dependencyManagement>
    <dependencies>
      <dependency>
        <groupId>org.example.library</groupId>
        <artifactId>library-adapter</artifactId>
        <version>1.4.0</version>
      </dependency>
      <dependency>
        <groupId>org.example.library</groupId>
        <artifactId>library-core</artifactId>
        <version>1.4.0</version>
      </dependency>
      <dependency>
        <groupId>org.example.library</groupId>
        <artifactId>library-extras</artifactId>
        <version>1.4.0</version>
      </dependency>
    </dependencies>
  </dependencyManagement>
</project>
```

`company-parent`'s management is absent: it is an external parent, and only the local parent chain is collapsed into the BOM. A BOM import declared in the BOM or in `common-pom.xml` stays an import, so an importer still receives what that BOM manages.

The consumer
------------

```xml
<dependencyManagement>
  <dependencies>
    <dependency>
      <groupId>org.example.library</groupId>
      <artifactId>library-bom</artifactId>
      <version>1.4.0</version>
      <type>pom</type>
      <scope>import</scope>
    </dependency>
  </dependencies>
</dependencyManagement>
```

The consumer manages `library-core`, `library-extras` and `library-adapter` at `1.4.0`, and nothing from `company-parent`. It needs neither `common-pom.xml` nor `company-parent` to resolve the BOM.

Without `flattenRelativePathParent`
-----------------------------------

With `flattenRelativePathParent=false`, the published BOM carries only its own entry, `library-adapter`. Use that when the local parent's entries should all stay out of the BOM.

To keep some inherited entries, enable `flattenRelativePathParent` and set [`reactorArtifactsOnly`](../usage.html#Limit_BOM_management_to_reactor_artifacts). For example, if the full reactor contains `library-core` and `library-adapter`, with neither project setting a skip property, the BOM keeps both entries and drops `library-extras` if it is absent from the reactor. Running with `-pl` does not change which of those entries qualify. BOM imports are kept.

The contract
------------

`standaloneBom` needs `pom` packaging, sets its flattened POM as the project's POM file without setting `updatePomFile` (Maven 3 installs and deploys it; see [Usage](../usage.html) for Maven 4), and fixes the handling of the parent, build, plugin management, properties, dependencies, repositories, profiles and `dependencyManagement`. `pomElements` may configure the other elements, but a `pomElements` entry that changes one of these, such as `<parent>keep</parent>`, fails the build.

See [Release-specific POMs](example-relative-path-parent.html) for collapsing local parents into published modules.
