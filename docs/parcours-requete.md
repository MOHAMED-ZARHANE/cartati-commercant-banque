# Parcours d'une requête

On prend l'exemple de `GET /api/users/me` : un utilisateur veut voir son profil.

```mermaid
sequenceDiagram
    participant C as Client
    participant G as Gateway
    participant E as Eureka
    participant U as user-service
    participant B as PostgreSQL
    U->>E: je suis disponible sur 8081
    G->>E: donne-moi la liste des services
    C->>G: GET /api/users/me (X-User-Id)
    G->>U: même requête + X-Correlation-Id
    U->>B: cherche l'utilisateur
    B-->>U: ligne de la table users
    U-->>G: 200 + profil en JSON
    G-->>C: 200 + profil en JSON
```

1. Le client appelle la gateway. Il ne sait pas où se trouve `user-service`.
2. La gateway ajoute un numéro à la requête, `X-Correlation-Id`. Avec ce numéro, on retrouve la même requête dans les logs des autres services.
3. Dans son `application.yml`, elle voit que `/api/users/**` va vers `lb://user-service`. L'adresse vient d'Eureka, l'annuaire où les services s'inscrivent.
4. `UserController` reçoit la requête et `CurrentUserProvider` cherche qui appelle. Si le compte est bloqué, ou si le mot de passe provisoire n'a pas été changé, ça s'arrête là avec une erreur.
5. `UserService` récupère l'utilisateur dans PostgreSQL avec `UserRepository`.
6. On renvoie un `UserResponse` et pas l'entité `User`. Comme ça, le mot de passe haché ne sort jamais.

Quand il y a une erreur, `GlobalExceptionHandler` renvoie un JSON avec un code :

- `UNAUTHENTICATED` (401) : pas d'en-tête `X-User-Id`, ou un id qui n'existe pas
- `ACCOUNT_BLOCKED` (403) : compte bloqué
- `PASSWORD_CHANGE_REQUIRED` (403) : mot de passe provisoire pas encore changé
- `FORBIDDEN_OPERATION` (403) : pas le bon rôle

## Le problème de X-User-Id

C'est l'appelant qui écrit cet en-tête, et le serveur le croit sans rien vérifier. C'est comme entrer dans une banque en disant « je suis le directeur » sans montrer de carte.

On l'a testé en local, sur une base de test, en utilisant seulement l'id de l'admin. On a pu voir son profil, et même créer un deuxième admin, sans jamais donner de mot de passe.

L'id est long et difficile à deviner, mais ce n'est pas un secret : on le reçoit à la connexion et il est écrit dans les logs.

En plus, `user-service` répond aussi directement sur le port 8081, donc on peut l'appeler sans passer par la gateway.

## Ce qu'on fera à la place

À la connexion, le serveur donnera un jeton JWT signé, avec l'id, le rôle et une date d'expiration. Si quelqu'un change son rôle dans le jeton, la signature n'est plus bonne et la requête est refusée. Il faudra le vérifier dans chaque service, pas seulement dans la gateway.
