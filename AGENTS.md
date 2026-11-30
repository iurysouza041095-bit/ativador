# Regras de build

- Sempre que o usuário pedir para compilar/gerar o app, assinar o APK com a chave que está na pasta do projeto:
  - Keystore: `iurysouza.jks`
  - Credenciais em `keystore.properties` (storePassword, keyAlias, keyPassword)
  - Configurada como `signingConfigs.release` em `app/build.gradle.kts`
- Comando de build assinado: `./gradlew assembleRelease`
- Não modificar o keystore, o `keystore.properties` nem as credenciais.