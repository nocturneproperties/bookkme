package com.bookk.business.domain.impl.operation.business

import com.bookk.business.domain.api.business.entity.BusinessLogo
import com.bookk.business.domain.api.business.entity.BusinessResource
import com.bookk.business.domain.api.business.entity.LogoImage
import com.bookk.business.domain.api.business.operation.SetBusinessLogo
import com.bookk.business.domain.datasource.BusinessDataSource
import com.bookk.business.domain.datasource.BusinessPermissionDataSource
import com.bookk.business.domain.datasource.RowLock
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.entity.Error
import library.permissions.PermissionAction
import library.permissions.assert
import kotlin.uuid.Uuid

internal class SetBusinessLogoImpl(
    private val businessDataSource: BusinessDataSource,
    private val businessPermissionDataSource: BusinessPermissionDataSource,
    private val transactionManager: TransactionManager,
) : SetBusinessLogo {
    override suspend fun invoke(userId: Uuid, businessId: Uuid, image: ByteArray): Result<BusinessLogo> {
        if (image.size > LogoImage.MAX_BYTES) return Result.failure(SetBusinessLogo.Error.FileTooLarge())
        val upload = UploadedLogo.read(image) ?: return Result.failure(SetBusinessLogo.Error.FormatUnsupported())
        if (!upload.isSquare()) return Result.failure(SetBusinessLogo.Error.NotSquare())
        if (!upload.fitsIn(LogoImage.MAX_SIZE)) return Result.failure(SetBusinessLogo.Error.DimensionsTooLarge())
        val logo = upload.reencode() ?: return Result.failure(SetBusinessLogo.Error.FormatUnsupported())

        return transactionManager.transaction {
            businessDataSource.lockBusiness(businessId, RowLock.EXCLUSIVE) ?: throw Error.NotFound()
            businessPermissionDataSource.getPermission(userId, businessId, BusinessResource.BUSINESS)
                .assert(PermissionAction.UPDATE)

            businessDataSource.setLogo(businessId, logo)
            BusinessLogo.of(businessId, logo.version())
        }
    }
}
