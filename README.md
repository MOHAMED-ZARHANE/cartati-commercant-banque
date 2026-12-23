# cartati-commercant-banque

CARTATI - Équipe A : le commerçant et sa banque

## Ce qu'il y a dans le dépôt

| Module | Rôle | Port |
|---|---|---|
| `discovery-service` | annuaire Eureka, il connaît l'adresse des services | 8761 |
| `gateway-service` | porte d'entrée, il envoie chaque requête au bon service | 8080 |
| `user-service` | utilisateurs, rôles et connexion | 8081 |

Il faut Java 21, Maven et Docker.

## Lancer en local

1. Copier `.env.example` en `.env` et choisir les mots de passe. Le fichier `.env` ne doit jamais être commité.

2. Démarrer la base :

```powershell
docker compose up -d
```

3. Ouvrir trois terminaux à la racine du projet, dans cet ordre.

Terminal 1 :

```powershell
mvn -pl discovery-service spring-boot:run
```

Terminal 2, la première ligne charge le `.env` :

```powershell
Get-Content .env | Where-Object { $_ -match '^[A-Z_]+=' } | ForEach-Object { $n,$v = $_ -split '=',2; Set-Item "env:$n" $v }
mvn -pl user-service spring-boot:run
```

Terminal 3 :

```powershell
mvn -pl gateway-service spring-boot:run
```

4. Ouvrir http://localhost:8761 : `USER-SERVICE` et `GATEWAY-SERVICE` doivent être UP. Il faut attendre environ 30 secondes.

### Si le port 8080 est déjà pris

C'est souvent le cas avec Oracle. On change le port de la gateway au lancement :

```powershell
mvn -pl gateway-service spring-boot:run "-Dspring-boot.run.arguments=--server.port=8088"
```

## Lancer les tests

```powershell
mvn -B clean verify
```

Les tests utilisent une base H2 en mémoire, Docker n'est pas nécessaire. Le même build tourne sur GitHub Actions à chaque pull request.
