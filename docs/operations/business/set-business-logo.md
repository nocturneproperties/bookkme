# Set business logo

`PUT /api/business/{id}/logo` → `SetBusinessLogo`

The body is `BusinessLogoRequest(image)`. The image is checked and re-encoded before any transaction opens, so a rejected upload never takes a database connection. The stored copy is decoded and encoded again with Java's image codecs, which drops every metadata chunk or segment the upload carried (a photo's EXIF location, PNG text). Its version is the first 16 hex digits of the stored bytes' SHA-256, so the version and bytes differ from the upload.

```mermaid
flowchart TD
    Start([PUT /api/business/id/logo]) --> Auth{JWT valid?}
    Auth -- No --> R401([401 Unauthorized])
    Auth -- Yes --> Size{image over 200 KB?}
    Size -- Yes --> R422s([422 BUSINESS_LOGO_FILE_TOO_LARGE 200065])
    Size -- No --> Header{UploadedLogo.read - PNG or JPEG signature and a readable header?}
    Header -- No --> R422f([422 BUSINESS_LOGO_FORMAT_UNSUPPORTED 200066])
    Header -- Yes --> Square{width equals height?}
    Square -- No --> R422q([422 BUSINESS_LOGO_NOT_SQUARE 200067])
    Square -- Yes --> Fits{both sides at most 256 px?}
    Fits -- No --> R422d([422 BUSINESS_LOGO_DIMENSIONS_TOO_LARGE 200068])
    Fits -- Yes --> Reencode{UploadedLogo.reencode - pixels decode and encode again?}
    Reencode -- No --> R422f
    Reencode -- Yes --> Tx[[Begin transaction]]
    Tx --> Lock{BusinessDataSource.lockBusiness id EXCLUSIVE - row exists?}
    Lock -- No --> R404n([404 Error.NotFound])
    Lock -- Yes --> Perm{BusinessPermissionDataSource.getPermission userId id BUSINESS - update?}
    Perm -- suspended employee --> R403([403 BUSINESS_EMPLOYEE_ACCESS_SUSPENDED 200034])
    Perm -- No --> R404p([404 Error.OperationNotAllowed])
    Perm -- Yes --> Write[BusinessDataSource.setLogo id logo - business.logo_version, replace the business_logo row]
    Write --> R200([200 BusinessLogo path and version])
```

No event is sent: no other service keeps the logo. Every business read (`GET /api/business/{id}`, `POST /api/business/bulk`, `GET /api/business/mine`) then carries `Business.logo` with the path `/api/business/{id}/logo?version=<version>`. `GET` on that path (`GetBusinessLogo`) needs no sign-in and answers the image with its content type, `ETag` set to the quoted version, `Cache-Control: public, max-age=31536000, immutable` when the `version` asked for is the current one and `public, no-cache` otherwise, `304` to a matching `If-None-Match`, and 404 `BUSINESS_LOGO_NOT_FOUND` (200069) when there is no logo. nginx (prod and the self-hosting setup) keeps the cacheable responses, those for the current version, in its `business_logos` cache, so the app reads each logo version about once, and limits every address to 60 requests a minute on that path, with a burst of 100 (`business_logo`). Deleting the business deletes its logo (`ON DELETE CASCADE`). [Remove business logo](delete-business-logo.md) clears it.
