# honest-annie-viewmodel

The view model of the web application, see [honest-annie-web](../honest-annie-web):
the state it shows, see [CogitationViewModel.kt](src/commonMain/kotlin/CogitationViewModel.kt),
of the cogitations a `CogitationService` has, see [CogitationService.kt](src/commonMain/kotlin/CogitationService.kt),
with no DOM.

The service of a server of recorded cogitations, see [HttpCogitationService.kt](src/commonMain/kotlin/HttpCogitationService.kt),
is given a Ktor client configured by `annieApi`, see [AnnieApi.kt](src/commonMain/kotlin/AnnieApi.kt),
with the base of the API of the server,
an application adding the engine of its platform.

Beyond the Ktor client it depends only on the API, see [honest-annie-api](../honest-annie-api),
so that it is tested without a browser,
and that an application of another platform, e.g. a mobile one, can show the same.
