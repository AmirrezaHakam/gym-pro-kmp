package com.gympro.app

import com.gympro.app.feature.pos.PosViewModel
import com.gympro.domain.dto.PagedResponse
import com.gympro.domain.dto.PosCheckoutRequest
import com.gympro.domain.model.Invoice
import com.gympro.domain.model.InvoiceStatus
import com.gympro.domain.model.Product
import com.gympro.domain.repository.MemberRepository
import com.gympro.domain.repository.PosRepository
import com.gympro.domain.repository.ProductRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import java.io.IOException
import java.lang.reflect.Proxy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

@OptIn(ExperimentalCoroutinesApi::class)
class PosCheckoutRetryTest {
    @Test
    fun unchangedCheckoutReusesKeyAndChangedCartGetsNewKey() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val submissions = mutableListOf<Pair<PosCheckoutRequest, String>>()
            val pos = object : PosRepository {
                override suspend fun checkout(request: PosCheckoutRequest, idempotencyKey: String): Result<Invoice> {
                    submissions += request to idempotencyKey
                    return Result.failure(IOException("Checkout response lost"))
                }

                override suspend fun listInvoices(
                    shiftId: String?,
                    memberId: String?,
                    status: InvoiceStatus?,
                    page: Int,
                    pageSize: Int,
                ): Result<PagedResponse<Invoice>> = error("Unexpected invoice list request")

                override suspend fun getInvoiceDetail(invoiceId: String): Result<Invoice> =
                    error("Unexpected invoice detail request")

                override suspend fun voidInvoice(invoiceId: String, reason: String, idempotencyKey: String): Result<Invoice> =
                    error("Unexpected invoice void request")
            }
            val viewModel = PosViewModel(unusedRepository<ProductRepository>(), pos, unusedRepository<MemberRepository>())
            val product = Product("product", "SKU", "Water", "Drinks", 10_000, stockQty = 3, updatedAtMs = 1)

            viewModel.addToCart(product)
            viewModel.fillRemainingAndCheckout {}
            viewModel.fillRemainingAndCheckout {}
            runCurrent()
            assertEquals(1, submissions.size)

            viewModel.submitCheckout {}
            runCurrent()
            assertEquals(submissions[0], submissions[1])

            viewModel.incrementCart(product.id)
            viewModel.fillRemainingAndCheckout {}
            runCurrent()
            assertEquals(2, submissions[2].first.items.single().qty)
            assertNotEquals(submissions[0].second, submissions[2].second)
        } finally {
            Dispatchers.resetMain()
        }
    }

    private inline fun <reified T : Any> unusedRepository(): T =
        T::class.java.cast(Proxy.newProxyInstance(javaClass.classLoader, arrayOf(T::class.java)) { _, method, _ ->
            error("Unexpected repository call ${method.name}")
        })
}
