/*
 * Copyright 2026 HM Revenue & Customs
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package uk.gov.hmrc.singlecustomeraccountwrapperdata.controllers

import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.{reset, when}
import org.scalatest.matchers.should.Matchers.shouldBe
import play.api.http.HeaderNames
import play.api.i18n.MessagesApi
import play.api.libs.json.Json
import play.api.mvc.AnyContentAsEmpty
import play.api.test.CSRFTokenHelper.CSRFFRequestHeader
import play.api.test.Helpers.{contentAsString, defaultAwaitTimeout, status}
import play.api.test.{FakeRequest, Helpers}
import uk.gov.hmrc.auth.core.AffinityGroup.Individual
import uk.gov.hmrc.auth.core.retrieve.Credentials
import uk.gov.hmrc.auth.core.{AuthConnector, ConfidenceLevel, CredentialStrength, Enrolment, Enrolments}
import uk.gov.hmrc.http.{Authorization, HeaderCarrier, SessionKeys}
import uk.gov.hmrc.singlecustomeraccountwrapperdata.config.{AppConfig, UrBanner, UrBannersConfig, Webchat, WebchatConfig, WrapperConfig}
import uk.gov.hmrc.singlecustomeraccountwrapperdata.connectors.FandFConnector
import uk.gov.hmrc.singlecustomeraccountwrapperdata.controllers.actions.AuthActionImpl
import uk.gov.hmrc.singlecustomeraccountwrapperdata.fixtures.BaseSpec
import uk.gov.hmrc.singlecustomeraccountwrapperdata.fixtures.RetrievalOps.Ops
import uk.gov.hmrc.singlecustomeraccountwrapperdata.models.TrustedHelper

import scala.concurrent.Future

class ScaWrapperControllerSpec extends BaseSpec {

  lazy val messagesApi: MessagesApi = injector.instanceOf[MessagesApi]
  lazy val appConfig: AppConfig     = injector.instanceOf[AppConfig]

  lazy val wrapperConfig: WrapperConfig = new WrapperConfig(appConfig)(messagesApi)

  override implicit val hc: HeaderCarrier    = HeaderCarrier(authorization = Some(Authorization("Bearer 123")))
  val mockAuthConnector: AuthConnector       = mock[AuthConnector]
  val mockFandFConnector: FandFConnector     = mock[FandFConnector]
  lazy val authAction                        = new AuthActionImpl(mockAuthConnector, messagesControllerComponents, mockFandFConnector)
  lazy val mockBannerConfig: UrBannersConfig = mock[UrBannersConfig]
  lazy val mockWebchatConfig: WebchatConfig  = mock[WebchatConfig]

  private val controller =
    new ScaWrapperController(
      Helpers.stubControllerComponents(),
      appConfig,
      wrapperConfig,
      mockBannerConfig,
      mockWebchatConfig,
      authAction
    )

  val nino = "AA999999A"

  override def beforeEach(): Unit = {
    super.beforeEach()
    reset(mockBannerConfig, mockWebchatConfig, mockFandFConnector)

    when(mockBannerConfig.getUrBannersByService).thenReturn(Map.empty)
    when(mockWebchatConfig.getWebchatUrlsByService).thenReturn(Map.empty)
    when(mockFandFConnector.getTrustedHelper()(any())).thenReturn(Future.successful(None))
    when(mockAuthConnector.authorise[AuthRetrievals](any(), any())(any(), any())) thenReturn Future.successful(
      Some(nino) ~
        Some(Individual) ~
        Enrolments(fakeSaEnrolments("11111111", "Activated")) ~
        Some(Credentials("id", "type")) ~
        Some(CredentialStrength.strong) ~
        ConfidenceLevel.L200 ~
        Some("profileUrl")
    )
  }

  "The Wrapper data API" must {

    "return the normal menu without BTA config" in {
      when(mockAuthConnector.authorise[AuthRetrievals](any(), any())(any(), any())) thenReturn Future.successful(
        Some(nino) ~
          Some(Individual) ~
          Enrolments(Set.empty) ~
          Some(Credentials("id", "type")) ~
          Some(CredentialStrength.strong) ~
          ConfidenceLevel.L200 ~
          Some("profileUrl")
      )

      val lang: String = "en"
      val result       = controller.wrapperData(lang)(fakeRequest)

      status(result) shouldBe 200
      contentAsString(result).contains("Profile and settings") mustBe true
      contentAsString(result).contains("Business tax account") mustBe false
    }

    "return the normal menu config with BTA" in {

      when(mockAuthConnector.authorise[AuthRetrievals](any(), any())(any(), any())) thenReturn Future.successful(
        Some(nino) ~
          Some(Individual) ~
          Enrolments(fakeSaEnrolments("11111111", "Activated")) ~
          Some(Credentials("id", "type")) ~
          Some(CredentialStrength.strong) ~
          ConfidenceLevel.L200 ~
          Some("profileUrl")
      )

      val lang: String = "en"
      val result       = controller.wrapperData(lang)(fakeRequest)

      status(result) shouldBe 200
      contentAsString(result).contains("Business tax account") mustBe true
    }

    "BTA menu item" when {

      def stubAuth(
        enrolments: Set[Enrolment],
        confidenceLevel: ConfidenceLevel = ConfidenceLevel.L200,
        credentialStrength: String = CredentialStrength.strong
      ): Unit =
        when(mockAuthConnector.authorise[AuthRetrievals](any(), any())(any(), any())) thenReturn Future.successful(
          Some(nino) ~
            Some(Individual) ~
            Enrolments(enrolments) ~
            Some(Credentials("id", "type")) ~
            Some(credentialStrength) ~
            confidenceLevel ~
            Some("profileUrl")
        )

      def btaCount(body: String): Int = "Business tax account".r.findAllMatchIn(body).length

      "the user has an activated HMRC-MTD-IT enrolment only" must {
        "include BTA" in {
          stubAuth(fakeMtdItEnrolments("XAIT00000000001", "Activated"))
          val result = controller.wrapperData("en")(fakeRequest)
          status(result) shouldBe 200
          btaCount(contentAsString(result)) mustBe 1
        }
      }

      "the user has activated IR-SA and HMRC-MTD-IT enrolments" must {
        "include BTA once" in {
          stubAuth(fakeSaEnrolments("11111111", "Activated") ++ fakeMtdItEnrolments("XAIT00000000001", "Activated"))
          val result = controller.wrapperData("en")(fakeRequest)
          status(result) shouldBe 200
          btaCount(contentAsString(result)) mustBe 1
        }
      }

      "the user's HMRC-MTD-IT enrolment is not activated" must {
        "not include BTA" in {
          stubAuth(fakeMtdItEnrolments("XAIT00000000001", "NotYetActivated"))
          val result = controller.wrapperData("en")(fakeRequest)
          status(result) shouldBe 200
          btaCount(contentAsString(result)) mustBe 0
        }
      }

      "the user only has an unrelated enrolment" must {
        "not include BTA" in {
          stubAuth(Set(Enrolment("HMRC-MTD-VAT", Seq.empty, "Activated")))
          val result = controller.wrapperData("en")(fakeRequest)
          status(result) shouldBe 200
          btaCount(contentAsString(result)) mustBe 0
        }
      }

      "the user is a trusted helper and has an activated HMRC-MTD-IT enrolment" must {
        "not include BTA" in {
          stubAuth(fakeMtdItEnrolments("XAIT00000000001", "Activated"))
          when(mockFandFConnector.getTrustedHelper()(any())).thenReturn(
            Future.successful(Some(TrustedHelper("principal Name", "attorneyName", "returnLink", Some(nino))))
          )
          val result = controller.wrapperData("en")(fakeRequest)
          status(result) shouldBe 200
          btaCount(contentAsString(result)) mustBe 0
        }
      }

      "the user is below CL200 and has an activated HMRC-MTD-IT enrolment" must {
        "not include BTA" in {
          stubAuth(
            fakeMtdItEnrolments("XAIT00000000001", "Activated"),
            confidenceLevel = ConfidenceLevel.L50,
            credentialStrength = CredentialStrength.weak
          )
          val result = controller.wrapperData("en")(fakeRequest)
          status(result) shouldBe 200
          btaCount(contentAsString(result)) mustBe 0
        }
      }
    }

    "return a list of UR banners for calling service when there are matching banners" in {
      val returnedBanner = UrBanner("Banner Page", "Banner Link", isEnabled = true)

      lazy val fakeRequest: FakeRequest[AnyContentAsEmpty.type] = FakeRequest("", "")
        .withHeaders(HeaderNames.USER_AGENT -> "test-frontend")
        .withSession(SessionKeys.sessionId -> "foo")
        .withCSRFToken
        .asInstanceOf[FakeRequest[AnyContentAsEmpty.type]]

      when(mockBannerConfig.getUrBannersByService).thenReturn(
        Map("test-frontend" -> List(returnedBanner))
      )

      val lang: String = "en"
      val result       = controller.wrapperData(lang)(fakeRequest)

      contentAsString(result).contains(Json.toJson(returnedBanner).toString) mustBe true
    }

    "return an empty list of UR banners when there are no matching banners for calling service" in {
      val returnedBanner = UrBanner("Banner Page", "Banner Link", isEnabled = true)

      val fakeRequest: FakeRequest[AnyContentAsEmpty.type] = FakeRequest("", "")
        .withHeaders(HeaderNames.USER_AGENT -> "different-frontend")
        .withSession(SessionKeys.sessionId -> "foo")
        .withCSRFToken
        .asInstanceOf[FakeRequest[AnyContentAsEmpty.type]]

      when(mockBannerConfig.getUrBannersByService).thenReturn(
        Map("test-frontend" -> List(returnedBanner))
      )

      val lang: String = "en"
      val result       = controller.wrapperData(lang)(fakeRequest)

      contentAsString(result).contains("\"urBanners\":[]") mustBe true
    }

    "return a list of webchat enabled pages when there are matching pages for calling service" in {
      val returnedPages =
        List(
          Webchat("Banner Page", "skin", isEnabled = true, "chatType"),
          Webchat("Second Page", "skin", isEnabled = false, "chatType")
        )

      val fakeRequest: FakeRequest[AnyContentAsEmpty.type] = FakeRequest("", "")
        .withHeaders(HeaderNames.USER_AGENT -> "test-frontend")
        .withSession(SessionKeys.sessionId -> "foo")
        .withCSRFToken
        .asInstanceOf[FakeRequest[AnyContentAsEmpty.type]]

      when(mockWebchatConfig.getWebchatUrlsByService).thenReturn(
        Map("test-frontend" -> returnedPages)
      )

      val lang: String = "en"
      val result       = controller.wrapperData(lang)(fakeRequest)

      contentAsString(result).contains(Json.toJson(returnedPages).toString) mustBe true
    }

    "return an empty list of Webchat pages when there are no matching pages for calling service" in {
      val returnedPages =
        List(
          Webchat("Banner Page", "skin", isEnabled = true, "chatType"),
          Webchat("Second Page", "skin", isEnabled = false, "chatType")
        )

      val fakeRequest: FakeRequest[AnyContentAsEmpty.type] = FakeRequest("", "")
        .withHeaders(HeaderNames.USER_AGENT -> "different-frontend")
        .withSession(SessionKeys.sessionId -> "foo")
        .withCSRFToken
        .asInstanceOf[FakeRequest[AnyContentAsEmpty.type]]

      when(mockWebchatConfig.getWebchatUrlsByService).thenReturn(
        Map("test-frontend" -> returnedPages)
      )

      val lang: String = "en"
      val result       = controller.wrapperData(lang)(fakeRequest)

      contentAsString(result).contains("\"webchatPages\":[]") mustBe true
    }
  }
}
