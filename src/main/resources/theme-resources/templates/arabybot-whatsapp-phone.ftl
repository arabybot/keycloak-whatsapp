<#import "template.ftl" as layout>
<#import "arabybot-whatsapp-fields.ftl" as fields>
<@layout.registrationLayout displayMessage=!messagesPerField.existsError('phone'); section>
    <#if section = "header">
        ${msg("arabybotPhoneTitle")}
    <#elseif section = "form">
        <form id="kc-arabybot-phone-form" class="${properties.kcFormClass!}" action="${url.loginAction}" method="post">
            <p>${msg("arabybotPhoneText")}</p>
            <@fields.field name="phone" label=msg("arabybotPhoneLabel") value=arabybotTyped hint=msg("arabybotPhoneHint")
                type="tel" inputmode="tel" autocomplete="tel"/>
            <div class="${properties.kcFormGroupClass!}">
                <div class="${properties.kcFormButtonsClass!}">
                    <@fields.main label=msg("arabybotSend")/>
                    <#if isAppInitiatedAction??>
                        <@fields.other label=msg("doCancel") name="cancel-aia"/>
                    </#if>
                </div>
            </div>
        </form>
    </#if>
</@layout.registrationLayout>
