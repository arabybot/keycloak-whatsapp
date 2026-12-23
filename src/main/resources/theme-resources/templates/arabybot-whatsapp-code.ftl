<#import "template.ftl" as layout>
<#import "arabybot-whatsapp-fields.ftl" as fields>
<@layout.registrationLayout displayMessage=!(arabybotWaiting && messagesPerField.existsError('code')); section>
    <#if section = "header">
        ${msg("arabybotCodeTitle")}
    <#elseif section = "form">
        <form id="kc-arabybot-code-form" class="${properties.kcFormClass!}" action="${url.loginAction}" method="post">
            <#if arabybotWaiting>
                <p>${msg("arabybotCodeSentTo")} <bdi dir="ltr">${arabybotPhone}</bdi></p>
                <@fields.field name="code" label=msg("arabybotCodeLabel") autocomplete="one-time-code"/>
            <#else>
                <p>${msg("arabybotCodeNotSent")} <bdi dir="ltr">${arabybotPhone}</bdi></p>
            </#if>
            <div class="${properties.kcFormGroupClass!}">
                <div class="${properties.kcFormButtonsClass!}">
                    <#if arabybotWaiting>
                        <@fields.main label=msg("arabybotCheck")/>
                        <@fields.other label=msg("arabybotResend") name="resend"/>
                    <#else>
                        <@fields.main label=msg("arabybotSend") name="resend"/>
                    </#if>
                    <#if arabybotCanChange>
                        <@fields.other label=msg("arabybotChange") name="change"/>
                    </#if>
                    <#if isAppInitiatedAction??>
                        <@fields.other label=msg("doCancel") name="cancel-aia"/>
                    </#if>
                </div>
            </div>
        </form>
    </#if>
</@layout.registrationLayout>
