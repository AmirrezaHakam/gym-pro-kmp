package com.gympro.server.service

import com.gympro.domain.calculator.WacInventoryCalculator
import com.gympro.domain.dto.AdjustInventoryRequest
import com.gympro.domain.dto.CreateProductRequest
import com.gympro.domain.dto.PagedResponse
import com.gympro.domain.dto.StockInRequest
import com.gympro.domain.dto.UpdateProductRequest
import com.gympro.domain.model.AuditSeverity
import com.gympro.domain.model.InventoryMovement
import com.gympro.domain.model.InventoryMovementType
import com.gympro.domain.model.Product
import com.gympro.domain.model.StaffRole
import com.gympro.server.db.InventoryMovementsTable
import com.gympro.server.db.ProductsTable
import com.gympro.server.plugins.AppException
import io.ktor.http.HttpStatusCode
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import java.util.UUID

class ProductAndInventoryService(private val database: Database) {

    fun listProducts(
        query: String,
        category: String?,
        lowStockOnly: Boolean,
        activeOnly: Boolean,
        actorRole: StaffRole,
    ): List<Product> = transaction(database) {
        val qLower = query.trim().lowercase()
        val catFilter = category?.trim()?.takeIf { it.isNotEmpty() }
        val maskCost = actorRole == StaffRole.RECEPTIONIST

        ProductsTable.selectAll()
            .orderBy(ProductsTable.name, SortOrder.ASC)
            .map { it.toProduct() }
            .filter { p ->
                val matchesActive = !activeOnly || p.isActive
                val matchesCat = catFilter == null || p.category.equals(catFilter, ignoreCase = true)
                val matchesLowStock = !lowStockOnly || p.stockQty <= p.minStockAlert
                val matchesQuery = qLower.isEmpty() ||
                    p.name.lowercase().contains(qLower) ||
                    p.sku.lowercase().contains(qLower) ||
                    p.category.lowercase().contains(qLower)
                matchesActive && matchesCat && matchesLowStock && matchesQuery
            }
            .map { p ->
                if (maskCost) p.copy(wacCostToman = null, lastCostToman = null) else p
            }
    }

    fun createProductInTx(staffId: String, request: CreateProductRequest): Product {
        val sku = request.sku.trim().uppercase()
        val name = request.name.trim()
        val category = request.category.trim().uppercase().ifEmpty { "GENERAL" }

        if (sku.isEmpty() || name.isEmpty()) {
            throw AppException(
                status = HttpStatusCode.BadRequest,
                code = "VALIDATION_ERROR",
                messageFa = "کد کالا (SKU) و نام محصول الزامی است.",
            )
        }
        if (request.salePriceToman < 0L || request.initialStockQty < 0 || request.initialUnitCostToman < 0L || request.minStockAlert < 0) {
            throw AppException(
                status = HttpStatusCode.BadRequest,
                code = "VALIDATION_ERROR",
                messageFa = "قیمت، موجودی اولیه و نقطه هشدار نمی‌توانند منفی باشند.",
            )
        }

        val duplicateSku = ProductsTable.selectAll()
            .where { ProductsTable.sku eq sku }
            .limit(1)
            .any()
        if (duplicateSku) {
            throw AppException(
                status = HttpStatusCode.Conflict,
                code = "DUPLICATE_SKU",
                messageFa = "کالایی با این کد (SKU) قبلاً ثبت شده است.",
            )
        }

        val nowMs = System.currentTimeMillis()
        val productId = UUID.randomUUID().toString()
        val initialWac = if (request.initialStockQty > 0) request.initialUnitCostToman else 0L

        ProductsTable.insert {
            it[id] = productId
            it[ProductsTable.sku] = sku
            it[ProductsTable.name] = name
            it[ProductsTable.category] = category
            it[salePriceToman] = request.salePriceToman
            it[lastCostToman] = request.initialUnitCostToman
            it[wacCostToman] = initialWac
            it[stockQty] = request.initialStockQty
            it[minStockAlert] = request.minStockAlert
            it[isActive] = 1
            it[updatedAtMs] = nowMs
        }

        if (request.initialStockQty > 0) {
            val movementId = UUID.randomUUID().toString()
            InventoryMovementsTable.insert {
                it[id] = movementId
                it[InventoryMovementsTable.productId] = productId
                it[movementType] = InventoryMovementType.PURCHASE_IN.name
                it[qtyDelta] = request.initialStockQty
                it[unitCostToman] = request.initialUnitCostToman
                it[resultingStock] = request.initialStockQty
                it[resultingWac] = initialWac
                it[referenceType] = "PURCHASE_ORDER"
                it[referenceId] = movementId
                it[note] = "موجودی اولیه هنگام تعریف کالا"
                it[InventoryMovementsTable.staffId] = staffId
                it[createdAtMs] = nowMs
            }
        }

        AuditService.appendInTx(
            staffId = staffId,
            actionType = "PRODUCT_CREATED",
            severity = AuditSeverity.INFO,
            entityType = "PRODUCT",
            entityId = productId,
            description = "ایجاد کالای $name ($sku) با قیمت ${request.salePriceToman} تومان",
            metadataJson = """{"sku":"$sku","initialStockQty":${request.initialStockQty},"wacCostToman":$initialWac}""",
            timestampMs = nowMs,
        )

        return ProductsTable.selectAll()
            .where { ProductsTable.id eq productId }
            .single()
            .toProduct()
    }

    fun updateProductInTx(
        staffId: String,
        productId: String,
        request: UpdateProductRequest,
    ): Product {
        val existing = ProductsTable.selectAll()
            .where { ProductsTable.id eq productId }
            .limit(1)
            .firstOrNull()
            ?.toProduct()
            ?: throw AppException(
                status = HttpStatusCode.NotFound,
                code = "PRODUCT_NOT_FOUND",
                messageFa = "کالای مورد نظر یافت نشد.",
            )

        val newName = request.name?.trim()?.ifEmpty { null } ?: existing.name
        val newCategory = request.category?.trim()?.uppercase()?.ifEmpty { null } ?: existing.category
        val newSalePrice = request.salePriceToman ?: existing.salePriceToman
        val newMinAlert = request.minStockAlert ?: existing.minStockAlert
        val newActive = request.isActive ?: existing.isActive

        if (newSalePrice < 0L || newMinAlert < 0) {
            throw AppException(
                status = HttpStatusCode.BadRequest,
                code = "VALIDATION_ERROR",
                messageFa = "قیمت فروش و حداقل موجودی نمی‌توانند منفی باشند.",
            )
        }

        val nowMs = System.currentTimeMillis()
        ProductsTable.update({ ProductsTable.id eq productId }) {
            it[name] = newName
            it[category] = newCategory
            it[salePriceToman] = newSalePrice
            it[minStockAlert] = newMinAlert
            it[isActive] = if (newActive) 1 else 0
            it[updatedAtMs] = nowMs
        }

        AuditService.appendInTx(
            staffId = staffId,
            actionType = "PRODUCT_UPDATED",
            severity = AuditSeverity.INFO,
            entityType = "PRODUCT",
            entityId = productId,
            description = "ویرایش مشخصات کالای $newName",
            metadataJson = """{"salePriceToman":$newSalePrice,"isActive":$newActive}""",
            timestampMs = nowMs,
        )

        return ProductsTable.selectAll()
            .where { ProductsTable.id eq productId }
            .single()
            .toProduct()
    }

    fun stockInInTx(
        staffId: String,
        productId: String,
        request: StockInRequest,
    ): Product {
        if (request.qtyAdded <= 0 || request.unitPurchaseCostToman < 0L) {
            throw AppException(
                status = HttpStatusCode.BadRequest,
                code = "VALIDATION_ERROR",
                messageFa = "تعداد ورودی باید مثبت و قیمت خرید نامنفی باشد.",
            )
        }

        val existing = ProductsTable.selectAll()
            .where { ProductsTable.id eq productId }
            .limit(1)
            .firstOrNull()
            ?.toProduct()
            ?: throw AppException(
                status = HttpStatusCode.NotFound,
                code = "PRODUCT_NOT_FOUND",
                messageFa = "کالای مورد نظر یافت نشد.",
            )

        val wacResult = WacInventoryCalculator.calculateStockIn(
            currentStock = existing.stockQty,
            currentWacToman = existing.wacCostToman ?: 0L,
            qtyAdded = request.qtyAdded,
            unitPurchaseCostToman = request.unitPurchaseCostToman,
        )
        val nowMs = System.currentTimeMillis()

        ProductsTable.update({ ProductsTable.id eq productId }) {
            it[stockQty] = wacResult.newStockQty
            it[wacCostToman] = wacResult.newWacCostToman
            it[lastCostToman] = wacResult.newLastCostToman
            it[updatedAtMs] = nowMs
        }

        val movementId = UUID.randomUUID().toString()
        InventoryMovementsTable.insert {
            it[id] = movementId
            it[InventoryMovementsTable.productId] = productId
            it[movementType] = InventoryMovementType.PURCHASE_IN.name
            it[qtyDelta] = request.qtyAdded
            it[unitCostToman] = request.unitPurchaseCostToman
            it[resultingStock] = wacResult.newStockQty
            it[resultingWac] = wacResult.newWacCostToman
            it[referenceType] = "PURCHASE_ORDER"
            it[referenceId] = movementId
            it[note] = request.note.trim()
            it[InventoryMovementsTable.staffId] = staffId
            it[createdAtMs] = nowMs
        }

        AuditService.appendInTx(
            staffId = staffId,
            actionType = "PRODUCT_STOCK_IN",
            severity = AuditSeverity.INFO,
            entityType = "PRODUCT",
            entityId = productId,
            description = "ورود ${request.qtyAdded} عدد ${existing.name} با فی ${request.unitPurchaseCostToman} تومان (میانگین موزون جدید: ${wacResult.newWacCostToman})",
            metadataJson = """{"qtyAdded":${request.qtyAdded},"unitCostToman":${request.unitPurchaseCostToman},"newStock":${wacResult.newStockQty},"newWacToman":${wacResult.newWacCostToman}}""",
            timestampMs = nowMs,
        )

        return ProductsTable.selectAll()
            .where { ProductsTable.id eq productId }
            .single()
            .toProduct()
    }

    fun adjustInventoryInTx(
        staffId: String,
        productId: String,
        request: AdjustInventoryRequest,
    ): Product {
        if (request.movementType != InventoryMovementType.ADJUSTMENT &&
            request.movementType != InventoryMovementType.WASTE
        ) {
            throw AppException(
                status = HttpStatusCode.BadRequest,
                code = "INVALID_MOVEMENT_TYPE",
                messageFa = "نوع تعدیل انبار نامعتبر است.",
            )
        }
        if (request.qtyDelta == 0) {
            throw AppException(
                status = HttpStatusCode.BadRequest,
                code = "VALIDATION_ERROR",
                messageFa = "تغییر تعداد نمی‌تواند صفر باشد.",
            )
        }
        if (request.movementType == InventoryMovementType.WASTE && request.qtyDelta > 0) {
            throw AppException(
                status = HttpStatusCode.BadRequest,
                code = "VALIDATION_ERROR",
                messageFa = "مقدار ضایعات باید منفی باشد.",
            )
        }
        if (request.note.isBlank()) {
            throw AppException(
                status = HttpStatusCode.BadRequest,
                code = "REASON_REQUIRED",
                messageFa = "ثبت توضیح برای تعدیل موجودی الزامی است.",
            )
        }

        val existing = ProductsTable.selectAll()
            .where { ProductsTable.id eq productId }
            .limit(1)
            .firstOrNull()
            ?.toProduct()
            ?: throw AppException(
                status = HttpStatusCode.NotFound,
                code = "PRODUCT_NOT_FOUND",
                messageFa = "کالای مورد نظر یافت نشد.",
            )

        val newStock = existing.stockQty + request.qtyDelta
        if (newStock < 0) {
            throw AppException(
                status = HttpStatusCode.Conflict,
                code = "INSUFFICIENT_STOCK",
                messageFa = "موجودی فعلی (${existing.stockQty}) برای این کاهش کافی نیست.",
                details = mapOf("productId" to productId, "availableStock" to existing.stockQty.toString()),
            )
        }

        val nowMs = System.currentTimeMillis()
        ProductsTable.update({ ProductsTable.id eq productId }) {
            it[stockQty] = newStock
            it[updatedAtMs] = nowMs
        }

        val existingWac = existing.wacCostToman ?: 0L
        val movementId = UUID.randomUUID().toString()
        InventoryMovementsTable.insert {
            it[id] = movementId
            it[InventoryMovementsTable.productId] = productId
            it[movementType] = request.movementType.name
            it[qtyDelta] = request.qtyDelta
            it[unitCostToman] = existingWac
            it[resultingStock] = newStock
            it[resultingWac] = existingWac
            it[referenceType] = "MANUAL"
            it[referenceId] = movementId
            it[note] = request.note.trim()
            it[InventoryMovementsTable.staffId] = staffId
            it[createdAtMs] = nowMs
        }

        AuditService.appendInTx(
            staffId = staffId,
            actionType = "INVENTORY_ADJUSTED",
            severity = AuditSeverity.WARNING,
            entityType = "PRODUCT",
            entityId = productId,
            description = "تعدیل موجودی ${existing.name} (${request.qtyDelta}): ${request.note.trim()}",
            metadataJson = """{"qtyDelta":${request.qtyDelta},"movementType":"${request.movementType.name}","newStock":$newStock}""",
            timestampMs = nowMs,
        )

        return ProductsTable.selectAll()
            .where { ProductsTable.id eq productId }
            .single()
            .toProduct()
    }

    fun listMovements(
        productId: String?,
        page: Int,
        pageSize: Int,
    ): PagedResponse<InventoryMovement> = transaction(database) {
        val baseQuery = if (!productId.isNullOrBlank()) {
            InventoryMovementsTable.selectAll()
                .where { InventoryMovementsTable.productId eq productId }
        } else {
            InventoryMovementsTable.selectAll()
        }

        val all = baseQuery
            .orderBy(InventoryMovementsTable.createdAtMs, SortOrder.DESC)
            .map { it.toInventoryMovement() }

        val safePage = page.coerceAtLeast(1)
        val safeSize = pageSize.coerceIn(1, 100)
        val from = ((safePage - 1) * safeSize).coerceAtMost(all.size)
        val to = (from + safeSize).coerceAtMost(all.size)

        PagedResponse(
            items = all.subList(from, to),
            page = safePage,
            pageSize = safeSize,
            totalCount = all.size.toLong(),
        )
    }

    companion object {
        fun ResultRow.toProduct(): Product = Product(
            id = this[ProductsTable.id],
            sku = this[ProductsTable.sku],
            name = this[ProductsTable.name],
            category = this[ProductsTable.category],
            salePriceToman = this[ProductsTable.salePriceToman],
            lastCostToman = this[ProductsTable.lastCostToman],
            wacCostToman = this[ProductsTable.wacCostToman],
            stockQty = this[ProductsTable.stockQty],
            minStockAlert = this[ProductsTable.minStockAlert],
            isActive = this[ProductsTable.isActive] == 1,
            updatedAtMs = this[ProductsTable.updatedAtMs],
        )

        fun ResultRow.toInventoryMovement(): InventoryMovement = InventoryMovement(
            id = this[InventoryMovementsTable.id],
            productId = this[InventoryMovementsTable.productId],
            movementType = InventoryMovementType.valueOf(this[InventoryMovementsTable.movementType]),
            qtyDelta = this[InventoryMovementsTable.qtyDelta],
            unitCostToman = this[InventoryMovementsTable.unitCostToman],
            resultingStock = this[InventoryMovementsTable.resultingStock],
            resultingWac = this[InventoryMovementsTable.resultingWac],
            referenceType = this[InventoryMovementsTable.referenceType],
            referenceId = this[InventoryMovementsTable.referenceId],
            note = this[InventoryMovementsTable.note],
            staffId = this[InventoryMovementsTable.staffId],
            createdAtMs = this[InventoryMovementsTable.createdAtMs],
        )
    }
}
