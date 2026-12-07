# TFI-ControlAcceso-API

API REST de gestión de usuarios y control de acceso, desarrollada con Spring Boot. La implementación proviene del proyecto `gestionUsuario` y conserva su lógica de negocio.

## Funcionalidades

- Alta de usuarios con estado activo y contador de intentos fallidos en cero.
- Inicio de sesión del administrador de acceso desde el embebido, mediante tarjeta y PIN.
- Inicio de sesión web con usuario y contraseña. El PIN del lector se configura por separado.
- Bloqueo del usuario al acumular tres PIN incorrectos en el lector.
- Registro de los inicios de sesión exitosos en `authentication_events`.
- Alta individual e importación CSV de patentes autorizadas.
- Registro y consulta de titulares de autos.

## Tecnologías y requisitos

- JDK 17 como versión objetivo del proyecto. La compilación también fue validada con JDK 21.
- Spring Boot 3.5.0 y Spring Data JPA.
- MySQL disponible para ejecutar la aplicación.
- Lombok y MapStruct para generación de código.
- Maven Wrapper incluido: no es necesario instalar Maven por separado.

La primera ejecución del wrapper requiere acceso a Internet para descargar Maven y las dependencias. Java debe estar disponible en `PATH`; si se define `JAVA_HOME`, debe apuntar al JDK.

## Configuración de la base de datos

La configuración se encuentra en [application.properties](src/main/resources/application.properties). Por defecto utiliza:

| Propiedad | Valor |
| --- | --- |
| Servidor | `localhost:3306` |
| Base de datos | `gestionusuario` |
| Usuario | `root` |
| Contraseña | `root` |
| Gestión del esquema | `spring.jpa.hibernate.ddl-auto=update` |

La URL incluye `createDatabaseIfNotExist=true`: la conexión puede crear la base si el usuario tiene permisos. Hibernate crea o actualiza las tablas al iniciar la aplicación. MySQL debe estar ejecutándose antes de iniciar la API.

El esquema usa `users.id` autogenerado y un `card_uid` único para operadores. Cada auto en `cars` apunta a su titular en `people`. Para migrar datos desde el esquema anterior, seguí las dos etapas de la [guía de migración](docs/migration.md).

Para usar otra conexión sin modificar el archivo, configurar las variables de entorno en la misma terminal de PowerShell desde la que se ejecutará la aplicación:

```powershell
$env:SPRING_DATASOURCE_URL = 'jdbc:mysql://localhost:3306/gestionusuario?createDatabaseIfNotExist=true&useSSL=false&serverTimezone=UTC'
$env:SPRING_DATASOURCE_USERNAME = 'tu_usuario'
$env:SPRING_DATASOURCE_PASSWORD = 'tu_clave'
```

## Ejecutar la aplicación

Clonar el repositorio y entrar en la rama `master`:

```powershell
git clone --branch master https://github.com/mariaSomephikhay/TFI-ControlAcceso-API.git
cd TFI-ControlAcceso-API
```

En Windows, desde PowerShell:

```powershell
.\mvnw.cmd spring-boot:run
```

En Linux o macOS:

```bash
sh mvnw spring-boot:run
```

La API utiliza por defecto `http://localhost:8080`. No incluye una interfaz web; sus operaciones se consumen mediante HTTP.

## Endpoints

### Acceso web

La aplicación requiere un operador activo en `users`. Las cuentas anteriores mantienen su contraseña web. Al primer ingreso válido, la API reemplaza la clave anterior por su hash PBKDF2. El campo nuevo `users.pin_card` empieza vacío. Cada operador configura su propio PIN desde la sesión web. Las credenciales nuevas se almacenan con hashes y sales independientes.

| Método | Ruta | Función |
| --- | --- | --- |
| GET | `/auth/csrf` | Obtener token y cookie antes de una escritura |
| POST | `/auth/login` | Formulario `username` y `password`, devuelve 204 o 401 |
| GET | `/auth/session` | Devuelve `username` y `pinConfigured` o 401 |
| POST | `/auth/pin` | JSON con `password` actual y `pinCard` de 1 a 12 dígitos, devuelve 204 |
| POST | `/auth/logout` | Invalida sesión y cookie, devuelve 204 |

Todas las operaciones administrativas exigen sesión. Para las escrituras web, incluido el login, conservar la cookie y enviar el token en `X-CSRF-TOKEN`. El token cambia al iniciar y cerrar sesión. En PowerShell se puede preparar la sesión así

```powershell
$base = 'http://localhost:8080'
$credentials = Get-Credential -Message 'Cuenta web de Acceso'
$csrf = Invoke-RestMethod "$base/auth/csrf" -SessionVariable session
Invoke-RestMethod "$base/auth/login" -Method Post -WebSession $session -Headers @{'X-CSRF-TOKEN'=$csrf.token} -Body @{username=$credentials.UserName; password=$credentials.GetNetworkCredential().Password}
$csrf = Invoke-RestMethod "$base/auth/csrf" -WebSession $session
$headers = @{'X-CSRF-TOKEN'=$csrf.token}
Invoke-RestMethod "$base/auth/session" -WebSession $session
```

La cookie es HttpOnly y SameSite Strict. La sesión expira tras 30 minutos de inactividad. En producción usar HTTPS y `SERVER_SERVLET_SESSION_COOKIE_SECURE=true`.

### Operadores

| Método | Ruta | Resultado exitoso | Error manejado por el controlador |
| --- | --- | --- | --- |
| POST | `/users/new` | `201 Created` | `400 Bad Request`; `409 Conflict` si el usuario ya existe |
| POST | `/users/login` | `200 OK` | `401 Unauthorized` |

### Crear un usuario

Ejemplo en PowerShell:

```powershell
$body = @{ username = 'operador_demo'; cardUid = 'A01B02CD'; password = 'solo-ejemplo'; pinCard = '0123' } | ConvertTo-Json
Invoke-RestMethod -Method Post -Uri 'http://localhost:8080/users/new' -WebSession $session -Headers $headers -ContentType 'application/json' -Body $body
```

Respuesta exitosa:

```text
Usuario creado exitosamente
```

Si el nombre de usuario o el UID ya existe, responde `409 Conflict` y conserva los datos del operador registrado.

### Validar tarjeta desde el embebido

El embebido envía `cardUid` y `pinCard` como texto. La API compara el PIN con el hash de `users.pin_card`. Este endpoint funciona sin sesión ni token CSRF y nunca genera una sesión web. El alta puede omitir `pinCard` si el operador lo configurará después.

```powershell
$body = @{ cardUid = 'A01B02CD'; pinCard = '0123' } | ConvertTo-Json
Invoke-RestMethod -Method Post -Uri 'http://localhost:8080/users/login' -ContentType 'application/json' -Body $body
```

Respuesta exitosa:

```text
Usuario logeado correctamente
```

Si el usuario no existe, el PIN falta o es incorrecto, o el usuario está bloqueado, el controlador responde con `401`.

Cada operador tiene un único UID de tarjeta en `users.card_uid`. El lector debe enviar ese UID y un PIN de 1 a 12 dígitos como texto para conservar los ceros iniciales.

Los dispositivos anteriores pueden enviar el mismo UID en `id` y el PIN en `password` como texto o entero. La búsqueda siempre usa `users.card_uid`. Se rechazan los UID contradictorios y las solicitudes que mezclan `pinCard` y `password`.

### Comportamiento del bloqueo

Cada PIN incorrecto incrementa `failedAttempts` si ya existe un PIN configurado. En el tercer fallo se desactiva al operador. Las siguientes peticiones web también quedan bloqueadas.

Los fallos del lector se acumulan incluso después de una lectura válida. Cada validación exitosa del lector genera un registro en `authentication_events`. Cambiar el PIN reinicia ese contador. Los errores de acceso web no se cuentan como fallos del lector.

### Registrar titulares

`POST /people` recibe `firstName`, `lastName`, `nationalId` y un `email` opcional. Devuelve `201` con el titular y su ID. Un documento ya registrado devuelve `409`. `GET /people` lista titulares y `GET /people/{id}` consulta uno.

### Cargar patentes

La carga individual guarda un `Car` con el titular indicado por `personId`. El campo `description` es opcional.

```powershell
$body = @{ numero = 'ab123cd'; personId = 1 } | ConvertTo-Json
Invoke-RestMethod -Method Post -Uri 'http://localhost:8080/patentes' -WebSession $session -Headers $headers -ContentType 'application/json' -Body $body
```

`POST /patentes` responde `201 Created` con `{"numero":"AB123CD"}`. Una patente inválida o la falta de `personId` devuelve `400`, un titular inexistente devuelve `404` y una patente duplicada devuelve `409`. Por defecto se aceptan letras A–Z y números 0–9, de 1 a 16 caracteres, después de quitar espacios externos y convertir a mayúsculas.

Los formatos permitidos se configuran como una lista en `application.properties`, usando índices consecutivos. La patente debe coincidir por completo con **al menos uno** de los patrones, después de normalizarla a mayúsculas. El valor predeterminado es `license-plates.patterns[0]=[A-Z0-9]{1,16}`. Para permitir dos formatos específicos, reemplazarlo por:

```properties
license-plates.patterns[0]=[A-Z]{2}[0-9]{3}
license-plates.patterns[1]=[0-9]{3}[A-Z]{2}
```

La aplicación no inicia si la lista está vacía o contiene una expresión regular inválida. Esta misma configuración se aplica a la carga individual y a cada fila del CSV.

Para importar varias patentes, enviar un CSV UTF-8 de **una columna** en `archivo` y el `personId` del titular de todo el lote a `POST /patentes/importar`. El archivo admite una cabecera opcional `patente`.

```text
patente
ABC123
AB123CD
```

Ejemplo en PowerShell:

```powershell
Invoke-RestMethod "$base/patentes/importar" -Method Post -WebSession $session -Headers $headers -Form @{archivo=(Get-Item .\patentes.csv); personId='1'}
```

La respuesta exitosa es `201 Created` con `{"cantidad":2}`. Por defecto, el archivo admite hasta 100000 bytes y 1000 patentes; esos límites se ajustan mediante `license-plates.import.max-file-bytes` y `license-plates.import.max-rows` en `application.properties`. Se validan todas las filas y se detectan duplicados tanto dentro del archivo como en la base antes de guardar; si alguna falla, no se importa ninguna. Los errores de formato devuelven `400`, los duplicados `409` y los archivos que exceden el límite de carga de Spring `413`.

### Consultar, modificar y dar de baja patentes

`GET /patentes` lista las patentes con `id`, `numero`, `createdAt` y `updatedAt`; `GET /patentes/{id}` devuelve una sola. La lista vacía responde `200 OK` con `[]`, y un ID inexistente responde `404 Not Found`.

`PUT /patentes/{id}` recibe `{"numero":"AB123CD"}`, normaliza y actualiza el número. Conserva el titular y responde `400` para un formato inválido, `409` por duplicado y `404` si el ID no existe. `DELETE /patentes/{id}` responde `204` al borrar y `404` si el ID no existe. La baja desvincula el auto de las estadías y conserva la patente detectada, las fechas y la marca que indica si estaba registrada.

La validación automática de acceso y el archivo de estadías siguen pendientes.

## Compilación y pruebas

En Windows:

```powershell
.\mvnw.cmd clean verify
```

En Linux o macOS:

```bash
sh mvnw clean verify
```

Las pruebas de operadores verifican el alta, duplicados, la auditoría, el bloqueo y la compatibilidad de las peticiones del embebido. Las pruebas de patentes cubren normalización, formatos inválidos, duplicados, importación, consulta, modificación, baja y respuestas HTTP. Estas pruebas utilizan repositorios simulados.

El proceso genera un JAR ejecutable:

```powershell
java -jar target/TFI-ControlAcceso-API-0.0.1-SNAPSHOT.jar
```

## Estructura

```text
src/main/java/com/unla/accesscontrol/
  AccessControlApplication.java  Entrada de Spring Boot
  config/                     Configuración de patentes y verificación del esquema
  controller/                 Endpoints de operadores, titulares y patentes
  dtos/                       Contratos HTTP de patentes
  entities/                   Entidades del modelo de acceso
  exceptions/                 Errores de negocio
  repository/                 Acceso a datos con Spring Data
  service/                    Interfaces de operadores, titulares y patentes
    impl/                     Lógica de servicio y transacciones
src/main/resources/
  application.properties      Configuración de la aplicación
src/test/java/com/unla/accesscontrol/
  OperatorServiceTests.java
```

Los controladores reciben las peticiones HTTP y llaman a las interfaces de servicio.
Las implementaciones aplican las reglas de negocio y acceden a datos mediante repositorios.

## Alcance actual

- El alta de operadores está protegida. En una instalación vacía hay que aprovisionar el primer operador de forma administrativa.
- No existe un endpoint de desbloqueo. Las cuentas bloqueadas requieren intervención del administrador.
- Las claves de cuentas preexistentes permanecen en su formato anterior hasta el primer ingreso web correcto.
