<#-- One text field and the buttons, in the markup of whichever login theme is on:
     the newer one (keycloak.v2) puts the input inside a styled span, the older one styles the input itself. -->
<#macro field name label value="" hint="" type="text" inputmode="numeric" autocomplete="off">
    <#local wrapped = properties.kcFormLabelTextClass?has_content>
    <#local failed = messagesPerField.existsError(name)>
    <div class="${properties.kcFormGroupClass!}">
        <div class="${wrapped?then(properties.kcFormGroupLabelClass!, properties.kcLabelWrapperClass!)}">
            <label for="${name}" class="${properties.kcLabelClass!}">
                <span class="${properties.kcFormLabelTextClass!}">${label}</span>
            </label>
        </div>
        <div class="${properties.kcInputWrapperClass!}">
            <#if wrapped><span class="${properties.kcInputClass!}<#if failed> ${properties.kcError!}</#if>"></#if>
            <input id="${name}" name="${name}" type="${type}" value="${value}" dir="ltr" autofocus required
                   inputmode="${inputmode}" autocomplete="${autocomplete}"
                   <#if !wrapped>class="${properties.kcInputClass!}"</#if>
                   <#if hint?has_content>aria-describedby="${name}-hint"</#if>
                   aria-invalid="${failed?c}"/>
            <#if wrapped></span></#if>
            <#if failed>
                <div class="${properties.kcInputHelperTextClass!}">
                    <div class="${properties.kcInputHelperTextItemClass!} ${properties.kcError!}">
                        <span id="input-error-${name}" class="${properties.kcInputErrorMessageClass!}" aria-live="polite">
                            ${kcSanitize(messagesPerField.get(name))?no_esc}
                        </span>
                    </div>
                </div>
            </#if>
            <#if hint?has_content><small id="${name}-hint">${hint}</small></#if>
        </div>
    </div>
</#macro>

<#macro main label name="login">
    <button id="arabybot-${name}" name="${name}" type="submit" value="true"
            class="${properties.kcButtonClass!} ${properties.kcButtonPrimaryClass!} ${properties.kcButtonBlockClass!} ${properties.kcButtonLargeClass!}">${label}</button>
</#macro>

<#macro other label name>
    <button id="arabybot-${name}" name="${name}" type="submit" value="true" formnovalidate
            class="${properties.kcButtonLinkClass!'pf-c-button pf-m-link'} ${properties.kcButtonBlockClass!}">${label}</button>
</#macro>
