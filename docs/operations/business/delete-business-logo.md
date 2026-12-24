# Remove business logo

`DELETE /api/business/{id}/logo` → `DeleteBusinessLogo`

```mermaid
flowchart TD
    Start([DELETE /api/business/id/logo]) --> Auth{JWT valid?}
    Auth -- No --> R401([401 Unauthorized])
    Auth -- Yes --> Tx[[Begin transaction]]
    Tx --> Lock{BusinessDataSource.lockBusiness id EXCLUSIVE - row exists?}
    Lock -- No --> R404n([404 Error.NotFound])
    Lock -- Yes --> Perm{BusinessPermissionDataSource.getPermission userId id BUSINESS - update?}
    Perm -- suspended employee --> R403([403 BUSINESS_EMPLOYEE_ACCESS_SUSPENDED 200034])
    Perm -- No --> R404p([404 Error.OperationNotAllowed])
    Perm -- Yes --> Delete[BusinessDataSource.deleteLogo id - business.logo_version NULL, delete the business_logo row]
    Delete --> R204([204 No Content])
```

Removing a logo the business doesn't have changes nothing and still answers 204. Business reads then carry no `Business.logo`, and `GET /api/business/{id}/logo` answers 404 `BUSINESS_LOGO_NOT_FOUND` (200069). See [Set business logo](set-business-logo.md).
