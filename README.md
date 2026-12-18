# Mi Negocio

Dos apps Android que comparten el proyecto de Firebase **cobros-escolares**:

| App | Para quién | Qué hace |
|---|---|---|
| **Mi Negocio** (`app/`) | Super y Usuarios | Super: nombre y logo del negocio, crea Usuarios, ve el resumen de todos. Usuario: productos con foto, venta en efectivo, gastos, regalos, reportes por día/semana/mes y ganancias por surtido. |
| **Generador Mi Negocio** (`generador/`) | Administrador | Ve las solicitudes, genera códigos (1, 3, 6, 12 meses o permanente), desactiva o elimina cuentas. |

## Puesta en marcha (una sola vez)

1. **Reglas de Firestore**: abre Firebase › Firestore Database › Reglas, borra todo, pega el contenido completo de `firestore.rules` y toca **Publicar**. Ese archivo ya incluye las reglas de Cobros Escolares, así que esa app sigue funcionando igual.
2. **Administrador**: instala el Generador, toca "Crear cuenta nueva" con tu correo y luego **"Ser el administrador"**. Solo la primera cuenta puede hacerlo.

## Cómo funciona

1. El dueño de un negocio instala Mi Negocio y toca **Registrar mi negocio** → queda como **Super**, pendiente de activar.
2. En el Generador aparece en **Solicitudes** → eliges los meses → **Generar código** → lo mandas por WhatsApp.
3. El Super escribe el código y entra. En **Usuarios** crea las cuentas de sus vendedores (correo y contraseña).
4. Cada Usuario también se activa con su propio código del Generador.
5. Al vencer la licencia, la app pide un código nuevo; los meses se suman a la fecha de vencimiento si sigue vigente.

## Compilar

Cada `push` compila los dos APK en **Actions** (artefactos `MiNegocio-apk` y `GeneradorMiNegocio-apk`).
