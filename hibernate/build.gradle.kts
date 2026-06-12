dependencies {
    api(project(":jpa"))

    api("org.hibernate.orm:hibernate-core:6.6.13.Final")
    implementation("org.hibernate.orm:hibernate-hikaricp:6.6.13.Final")

    runtimeOnly("com.h2database:h2:2.3.232")
    runtimeOnly("com.mysql:mysql-connector-j:9.2.0")
    runtimeOnly("org.mariadb.jdbc:mariadb-java-client:3.5.3")
}
