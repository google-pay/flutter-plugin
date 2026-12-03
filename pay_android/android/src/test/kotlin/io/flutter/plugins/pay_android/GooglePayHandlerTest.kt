/**
 * Copyright 2024 Google LLC
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package io.flutter.plugins.pay_android

import android.app.Activity
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.ResolvableApiException
import com.google.android.gms.common.api.Status
import com.google.android.gms.tasks.OnCompleteListener
import com.google.android.gms.tasks.Task
import com.google.android.gms.wallet.PaymentData
import com.google.android.gms.wallet.PaymentDataRequest
import com.google.android.gms.wallet.PaymentsClient
import com.google.android.gms.wallet.Wallet
import com.google.common.truth.Truth.assertThat
import io.flutter.plugin.common.EventChannel.EventSink
import io.flutter.plugin.common.MethodChannel
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.MockedStatic
import org.mockito.Mockito.any
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`


@RunWith(AndroidJUnit4::class)
class GooglePayHandlerTest {

    private val basicPaymentProfile = "{environment: 'TEST', transactionInfo: {}}"
    private val finalPaymentProfile =
        "{environment: 'TEST', transactionInfo: {totalPriceStatus: 'FINAL'}}"

    private val versionName = "0.0.0"
    private val paymentItems = listOf(
        mapOf(
            "type" to "total", "status" to "final_price", "amount" to "0"
        )
    )

    private lateinit var googlePayHandler: GooglePayHandler
    private lateinit var basicLoadPaymentDataCall: () -> Unit

    private lateinit var mockedActivity: Activity
    private lateinit var mockedPackageManager: PackageManager
    private lateinit var mockedPackageInfo: PackageInfo
    private lateinit var mockedResult: MethodChannel.Result
    private lateinit var mockedPaymentsClient: PaymentsClient
    private lateinit var mockedLoadPaymentDataTask: Task<PaymentData>
    private lateinit var mockedWallet: MockedStatic<Wallet>

    @Before
    fun setUp() {
        initializeMocks()

        googlePayHandler = GooglePayHandler(mockedActivity)
        basicLoadPaymentDataCall = {
            googlePayHandler.loadPaymentData(basicPaymentProfile, paymentItems)
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun initializeMocks() {
        mockedPackageInfo = PackageInfo()
        mockedPackageInfo.versionName = versionName

        mockedActivity = mock(Activity::class.java)
        mockedPackageManager = mock(PackageManager::class.java)
        `when`(mockedActivity.packageManager).thenReturn(mockedPackageManager)
        `when`(mockedPackageManager.getPackageInfo(mockedActivity.packageName, 0)).thenReturn(
                mockedPackageInfo
            )

        mockedResult = mock(MethodChannel.Result::class.java)
        mockedPaymentsClient = mock(PaymentsClient::class.java)
        mockedLoadPaymentDataTask = mock(Task::class.java) as Task<PaymentData>
        `when`(mockedPaymentsClient.loadPaymentData(any(PaymentDataRequest::class.java)))
            .thenReturn(mockedLoadPaymentDataTask)

        mockedWallet = mockStatic(Wallet::class.java)
        mockedWallet.`when`<Any> {
            Wallet.getPaymentsClient(
                any(Activity::class.java), any(Wallet.WalletOptions::class.java)
            )
        }.thenReturn(mockedPaymentsClient)
    }

    @Test
    fun loadPaymentDataRequestContainsTheRightPrice() {
        val paymentProfile = GooglePayHandler.buildPaymentProfile(
            finalPaymentProfile,
            onlyIncludeFields = listOf("environment", "transactionInfo"),
            paymentItems
        )

        val transactionInfo = paymentProfile.getJSONObject("transactionInfo")
        assertThat(transactionInfo.optString("totalPriceStatus")).isEqualTo("FINAL")
        assertThat(transactionInfo.optString("totalPrice")).isEqualTo(paymentItems.first()["amount"])
    }

    @Test
    fun showingThePaymentSelectorDoesNotReturnError() {
        assertThat(basicLoadPaymentDataCall()).isEqualTo(Unit)
    }

    @Test
    @Suppress("UNCHECKED_CAST")
    fun loadPaymentDataStartsResolutionOnResolvableApiException() {
        val resolvableException = mock(ResolvableApiException::class.java)
        `when`(mockedLoadPaymentDataTask.isSuccessful).thenReturn(false)
        `when`(mockedLoadPaymentDataTask.exception).thenReturn(resolvableException)
        `when`(mockedLoadPaymentDataTask.addOnCompleteListener(any())).thenAnswer { invocation ->
            val listener = invocation.getArgument<OnCompleteListener<PaymentData>>(0)
            listener.onComplete(mockedLoadPaymentDataTask)
            mockedLoadPaymentDataTask
        }

        basicLoadPaymentDataCall()

        verify(resolvableException).startResolutionForResult(mockedActivity, 991)
    }

    @Test
    @Suppress("UNCHECKED_CAST")
    fun loadPaymentDataReportsApiExceptionToEventSink() {
        val eventSink = mock(EventSink::class.java)
        googlePayHandler.setPaymentResultEventSink(eventSink)

        val apiException = ApiException(Status(CommonStatusCodes.DEVELOPER_ERROR, "Invalid request"))
        `when`(mockedLoadPaymentDataTask.isSuccessful).thenReturn(false)
        `when`(mockedLoadPaymentDataTask.exception).thenReturn(apiException)
        `when`(mockedLoadPaymentDataTask.addOnCompleteListener(any())).thenAnswer { invocation ->
            val listener = invocation.getArgument<OnCompleteListener<PaymentData>>(0)
            listener.onComplete(mockedLoadPaymentDataTask)
            mockedLoadPaymentDataTask
        }

        basicLoadPaymentDataCall()

        verify(eventSink).error(
            CommonStatusCodes.DEVELOPER_ERROR.toString(),
            "Invalid request",
            null
        )
    }

    @After
    fun cleanUp() {
        mockedWallet.close()
    }
}