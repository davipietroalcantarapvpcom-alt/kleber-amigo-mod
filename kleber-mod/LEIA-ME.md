# Kleber.jar (Fabric 1.21.11)

## Como gerar o .jar
1. Instale o JDK 21.
2. Entre em https://fabricmc.net/develop , escolha 1.21.11 e copie para o `gradle.properties`
   os valores de `yarn_mappings`, `loader_version`, `fabric_version` e `loom_version`.
3. Copie para esta pasta o `gradlew`, `gradlew.bat` e a pasta `gradle/` do template gerado no site.
4. Rode: `./gradlew build`  (Windows: `gradlew build`)
5. O mod fica em `build/libs/kleber-jar-0.1.0.jar` (não use o -sources). Coloque na pasta `mods` junto com o Fabric API.

## Teste rápido (comandos)
/kleber reset  -> reinicia a história
/kleber q1     -> pula direto para "quer ser meu amigo?"
/kleber m2     -> pula para os desafios com tempo
/kleber fq     -> pula para a pergunta final

## Finais
1 = bom (libertou o Kleber) | 2 = ruim (abandonou) | 3 = não quis ser amigo

## Skins
assets/kleber/textures/entity/kleber.png e kleber_horror.png (64x64, pode trocar).

## Ajustes
Missões: lista M1 e M2 no topo de KleberManager.java.
