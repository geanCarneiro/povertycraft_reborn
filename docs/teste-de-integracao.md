# Mod de teste de integração

O código e os recursos do teste ficam em `src/gametest`. O JAR principal contém apenas o mod de produção. A tarefa `integrationTestModJar` empacota o teste em `build/libs/povertycraft-integration-test-<versão>.jar`.

`build` também gera os dois JARs. Para executar os testes no ambiente de desenvolvimento, use `runClientGameTest`.

O JAR de integração depende do PovertyCraft e da API de testes de cliente do Fabric. Ele registra itens e abas de teste. Use-o somente no ambiente de testes.

A versão do mod de teste está em `src/gametest/resources/fabric.mod.json` e é independente da versão do mod principal. Quando o código, os recursos ou o contrato do teste mudarem, atualize essa versão, reconstrua o JAR e substitua a cópia anterior no ambiente de testes.
