package net.augustus.ui.account;

import net.raphimc.minecraftauth.MinecraftAuth;
import net.raphimc.minecraftauth.step.AbstractStep;
import net.raphimc.minecraftauth.step.java.session.StepFullJavaSession;

/**
 * The Microsoft login steps the alt manager stores accounts with. Kept free of game classes so the
 * launcher bridge can load it without starting Minecraft.
 */
public final class MicrosoftLoginSteps {
   public static final AbstractStep<?, StepFullJavaSession.FullJavaSession> EXTERNAL_BROWSER = localWebServer(
      "27843883-6e3b-42cb-9e51-4f55a700601e", "XboxLive.signin offline_access", "http://localhost", null
   );

   private MicrosoftLoginSteps() {
   }

   public static AbstractStep<?, StepFullJavaSession.FullJavaSession> localWebServer(String clientId, String scope, String redirectUri, String clientSecret) {
      return MinecraftAuth.builder()
         .withClientId(clientId)
         .withScope(scope)
         .withRedirectUri(redirectUri)
         .withClientSecret(clientSecret)
         .localWebServer()
         .withoutDeviceToken()
         .regularAuthentication("rp://api.minecraftservices.com/")
         .buildMinecraftJavaProfileStep(false);
   }

   /** Returns the step that refreshes a saved account of this type, or null for non-Microsoft types. */
   public static AbstractStep<?, StepFullJavaSession.FullJavaSession> forType(AccountLoginType type) {
      switch (type) {
         case MICROSOFT_DEVICE_CODE:
            return MinecraftAuth.JAVA_DEVICE_CODE_LOGIN;
         case MICROSOFT_CREDENTIALS:
            return MinecraftAuth.JAVA_CREDENTIALS_LOGIN;
         case MICROSOFT_EXTERNAL_BROWSER:
            return EXTERNAL_BROWSER;
         default:
            return null;
      }
   }
}
