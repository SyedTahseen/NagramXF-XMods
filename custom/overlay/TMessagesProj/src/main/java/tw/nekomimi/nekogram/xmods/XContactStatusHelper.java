package tw.nekomimi.nekogram.xmods;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;

public class XContactStatusHelper {

    private static final HashMap<String, String> COUNTRY_CALLING_CODES = new HashMap<>();
    private static final Set<String> CANADA_AREA_CODES = new HashSet<>(Arrays.asList(
            "204", "226", "236", "249", "250", "257", "263", "289",
            "306", "343", "354", "365", "367", "368", "382",
            "403", "416", "418", "428", "431", "437", "438",
            "450", "460", "474",
            "506", "514", "519", "548", "579", "581", "584", "587",
            "604", "613", "639", "647", "672", "683",
            "705", "709", "742", "753", "778", "780", "782",
            "807", "819", "825", "837", "867", "873", "879",
            "902", "905"
    ));

    static {
        COUNTRY_CALLING_CODES.put("1", "United States");
        COUNTRY_CALLING_CODES.put("1242", "Bahamas");
        COUNTRY_CALLING_CODES.put("1246", "Barbados");
        COUNTRY_CALLING_CODES.put("1264", "Anguilla");
        COUNTRY_CALLING_CODES.put("1268", "Antigua and Barbuda");
        COUNTRY_CALLING_CODES.put("1284", "British Virgin Islands");
        COUNTRY_CALLING_CODES.put("1340", "US Virgin Islands");
        COUNTRY_CALLING_CODES.put("1345", "Cayman Islands");
        COUNTRY_CALLING_CODES.put("1441", "Bermuda");
        COUNTRY_CALLING_CODES.put("1473", "Grenada");
        COUNTRY_CALLING_CODES.put("1649", "Turks and Caicos Islands");
        COUNTRY_CALLING_CODES.put("1664", "Montserrat");
        COUNTRY_CALLING_CODES.put("1670", "Northern Mariana Islands");
        COUNTRY_CALLING_CODES.put("1671", "Guam");
        COUNTRY_CALLING_CODES.put("1684", "American Samoa");
        COUNTRY_CALLING_CODES.put("1721", "Sint Maarten");
        COUNTRY_CALLING_CODES.put("1758", "Saint Lucia");
        COUNTRY_CALLING_CODES.put("1767", "Dominica");
        COUNTRY_CALLING_CODES.put("1784", "Saint Vincent and the Grenadines");
        COUNTRY_CALLING_CODES.put("1787", "Puerto Rico");
        COUNTRY_CALLING_CODES.put("1809", "Dominican Republic");
        COUNTRY_CALLING_CODES.put("1829", "Dominican Republic");
        COUNTRY_CALLING_CODES.put("1849", "Dominican Republic");
        COUNTRY_CALLING_CODES.put("1868", "Trinidad and Tobago");
        COUNTRY_CALLING_CODES.put("1869", "Saint Kitts and Nevis");
        COUNTRY_CALLING_CODES.put("1876", "Jamaica");
        COUNTRY_CALLING_CODES.put("1939", "Puerto Rico");

        COUNTRY_CALLING_CODES.put("7", "Russia");

        COUNTRY_CALLING_CODES.put("20", "Egypt");
        COUNTRY_CALLING_CODES.put("27", "South Africa");
        COUNTRY_CALLING_CODES.put("30", "Greece");
        COUNTRY_CALLING_CODES.put("31", "Netherlands");
        COUNTRY_CALLING_CODES.put("32", "Belgium");
        COUNTRY_CALLING_CODES.put("33", "France");
        COUNTRY_CALLING_CODES.put("34", "Spain");
        COUNTRY_CALLING_CODES.put("36", "Hungary");
        COUNTRY_CALLING_CODES.put("39", "Italy");
        COUNTRY_CALLING_CODES.put("40", "Romania");
        COUNTRY_CALLING_CODES.put("41", "Switzerland");
        COUNTRY_CALLING_CODES.put("43", "Austria");
        COUNTRY_CALLING_CODES.put("44", "United Kingdom");
        COUNTRY_CALLING_CODES.put("45", "Denmark");
        COUNTRY_CALLING_CODES.put("46", "Sweden");
        COUNTRY_CALLING_CODES.put("47", "Norway");
        COUNTRY_CALLING_CODES.put("48", "Poland");
        COUNTRY_CALLING_CODES.put("49", "Germany");

        COUNTRY_CALLING_CODES.put("51", "Peru");
        COUNTRY_CALLING_CODES.put("52", "Mexico");
        COUNTRY_CALLING_CODES.put("53", "Cuba");
        COUNTRY_CALLING_CODES.put("54", "Argentina");
        COUNTRY_CALLING_CODES.put("55", "Brazil");
        COUNTRY_CALLING_CODES.put("56", "Chile");
        COUNTRY_CALLING_CODES.put("57", "Colombia");
        COUNTRY_CALLING_CODES.put("58", "Venezuela");

        COUNTRY_CALLING_CODES.put("60", "Malaysia");
        COUNTRY_CALLING_CODES.put("61", "Australia");
        COUNTRY_CALLING_CODES.put("62", "Indonesia");
        COUNTRY_CALLING_CODES.put("63", "Philippines");
        COUNTRY_CALLING_CODES.put("64", "New Zealand");
        COUNTRY_CALLING_CODES.put("65", "Singapore");
        COUNTRY_CALLING_CODES.put("66", "Thailand");

        COUNTRY_CALLING_CODES.put("81", "Japan");
        COUNTRY_CALLING_CODES.put("82", "South Korea");
        COUNTRY_CALLING_CODES.put("84", "Vietnam");
        COUNTRY_CALLING_CODES.put("86", "China");

        COUNTRY_CALLING_CODES.put("90", "Turkey");
        COUNTRY_CALLING_CODES.put("91", "India");
        COUNTRY_CALLING_CODES.put("92", "Pakistan");
        COUNTRY_CALLING_CODES.put("93", "Afghanistan");
        COUNTRY_CALLING_CODES.put("94", "Sri Lanka");
        COUNTRY_CALLING_CODES.put("95", "Myanmar");
        COUNTRY_CALLING_CODES.put("98", "Iran");

        COUNTRY_CALLING_CODES.put("211", "South Sudan");
        COUNTRY_CALLING_CODES.put("212", "Morocco");
        COUNTRY_CALLING_CODES.put("213", "Algeria");
        COUNTRY_CALLING_CODES.put("216", "Tunisia");
        COUNTRY_CALLING_CODES.put("218", "Libya");
        COUNTRY_CALLING_CODES.put("220", "Gambia");
        COUNTRY_CALLING_CODES.put("221", "Senegal");
        COUNTRY_CALLING_CODES.put("222", "Mauritania");
        COUNTRY_CALLING_CODES.put("223", "Mali");
        COUNTRY_CALLING_CODES.put("224", "Guinea");
        COUNTRY_CALLING_CODES.put("225", "Ivory Coast");
        COUNTRY_CALLING_CODES.put("226", "Burkina Faso");
        COUNTRY_CALLING_CODES.put("227", "Niger");
        COUNTRY_CALLING_CODES.put("228", "Togo");
        COUNTRY_CALLING_CODES.put("229", "Benin");
        COUNTRY_CALLING_CODES.put("230", "Mauritius");
        COUNTRY_CALLING_CODES.put("231", "Liberia");
        COUNTRY_CALLING_CODES.put("232", "Sierra Leone");
        COUNTRY_CALLING_CODES.put("233", "Ghana");
        COUNTRY_CALLING_CODES.put("234", "Nigeria");
        COUNTRY_CALLING_CODES.put("235", "Chad");
        COUNTRY_CALLING_CODES.put("236", "Central African Republic");
        COUNTRY_CALLING_CODES.put("237", "Cameroon");
        COUNTRY_CALLING_CODES.put("238", "Cape Verde");
        COUNTRY_CALLING_CODES.put("239", "Sao Tome and Principe");
        COUNTRY_CALLING_CODES.put("240", "Equatorial Guinea");
        COUNTRY_CALLING_CODES.put("241", "Gabon");
        COUNTRY_CALLING_CODES.put("242", "Republic of the Congo");
        COUNTRY_CALLING_CODES.put("243", "DR Congo");
        COUNTRY_CALLING_CODES.put("244", "Angola");
        COUNTRY_CALLING_CODES.put("245", "Guinea-Bissau");
        COUNTRY_CALLING_CODES.put("246", "British Indian Ocean Territory");
        COUNTRY_CALLING_CODES.put("248", "Seychelles");
        COUNTRY_CALLING_CODES.put("249", "Sudan");
        COUNTRY_CALLING_CODES.put("250", "Rwanda");
        COUNTRY_CALLING_CODES.put("251", "Ethiopia");
        COUNTRY_CALLING_CODES.put("252", "Somalia");
        COUNTRY_CALLING_CODES.put("253", "Djibouti");
        COUNTRY_CALLING_CODES.put("254", "Kenya");
        COUNTRY_CALLING_CODES.put("255", "Tanzania");
        COUNTRY_CALLING_CODES.put("256", "Uganda");
        COUNTRY_CALLING_CODES.put("257", "Burundi");
        COUNTRY_CALLING_CODES.put("258", "Mozambique");
        COUNTRY_CALLING_CODES.put("260", "Zambia");
        COUNTRY_CALLING_CODES.put("261", "Madagascar");
        COUNTRY_CALLING_CODES.put("263", "Zimbabwe");
        COUNTRY_CALLING_CODES.put("264", "Namibia");
        COUNTRY_CALLING_CODES.put("265", "Malawi");
        COUNTRY_CALLING_CODES.put("266", "Lesotho");
        COUNTRY_CALLING_CODES.put("267", "Botswana");
        COUNTRY_CALLING_CODES.put("268", "Eswatini");
        COUNTRY_CALLING_CODES.put("269", "Comoros");
        COUNTRY_CALLING_CODES.put("290", "Saint Helena");
        COUNTRY_CALLING_CODES.put("291", "Eritrea");
        COUNTRY_CALLING_CODES.put("297", "Aruba");
        COUNTRY_CALLING_CODES.put("298", "Faroe Islands");
        COUNTRY_CALLING_CODES.put("299", "Greenland");

        COUNTRY_CALLING_CODES.put("350", "Gibraltar");
        COUNTRY_CALLING_CODES.put("351", "Portugal");
        COUNTRY_CALLING_CODES.put("352", "Luxembourg");
        COUNTRY_CALLING_CODES.put("353", "Ireland");
        COUNTRY_CALLING_CODES.put("354", "Iceland");
        COUNTRY_CALLING_CODES.put("355", "Albania");
        COUNTRY_CALLING_CODES.put("356", "Malta");
        COUNTRY_CALLING_CODES.put("357", "Cyprus");
        COUNTRY_CALLING_CODES.put("358", "Finland");
        COUNTRY_CALLING_CODES.put("359", "Bulgaria");
        COUNTRY_CALLING_CODES.put("370", "Lithuania");
        COUNTRY_CALLING_CODES.put("371", "Latvia");
        COUNTRY_CALLING_CODES.put("372", "Estonia");
        COUNTRY_CALLING_CODES.put("373", "Moldova");
        COUNTRY_CALLING_CODES.put("374", "Armenia");
        COUNTRY_CALLING_CODES.put("375", "Belarus");
        COUNTRY_CALLING_CODES.put("376", "Andorra");
        COUNTRY_CALLING_CODES.put("377", "Monaco");
        COUNTRY_CALLING_CODES.put("378", "San Marino");
        COUNTRY_CALLING_CODES.put("380", "Ukraine");
        COUNTRY_CALLING_CODES.put("381", "Serbia");
        COUNTRY_CALLING_CODES.put("382", "Montenegro");
        COUNTRY_CALLING_CODES.put("383", "Kosovo");
        COUNTRY_CALLING_CODES.put("385", "Croatia");
        COUNTRY_CALLING_CODES.put("386", "Slovenia");
        COUNTRY_CALLING_CODES.put("387", "Bosnia and Herzegovina");
        COUNTRY_CALLING_CODES.put("389", "North Macedonia");
        COUNTRY_CALLING_CODES.put("420", "Czech Republic");
        COUNTRY_CALLING_CODES.put("421", "Slovakia");
        COUNTRY_CALLING_CODES.put("423", "Liechtenstein");

        COUNTRY_CALLING_CODES.put("500", "Falkland Islands");
        COUNTRY_CALLING_CODES.put("501", "Belize");
        COUNTRY_CALLING_CODES.put("502", "Guatemala");
        COUNTRY_CALLING_CODES.put("503", "El Salvador");
        COUNTRY_CALLING_CODES.put("504", "Honduras");
        COUNTRY_CALLING_CODES.put("505", "Nicaragua");
        COUNTRY_CALLING_CODES.put("506", "Costa Rica");
        COUNTRY_CALLING_CODES.put("507", "Panama");
        COUNTRY_CALLING_CODES.put("508", "Saint Pierre and Miquelon");
        COUNTRY_CALLING_CODES.put("509", "Haiti");
        COUNTRY_CALLING_CODES.put("590", "Guadeloupe");
        COUNTRY_CALLING_CODES.put("591", "Bolivia");
        COUNTRY_CALLING_CODES.put("592", "Guyana");
        COUNTRY_CALLING_CODES.put("593", "Ecuador");
        COUNTRY_CALLING_CODES.put("594", "French Guiana");
        COUNTRY_CALLING_CODES.put("595", "Paraguay");
        COUNTRY_CALLING_CODES.put("596", "Martinique");
        COUNTRY_CALLING_CODES.put("597", "Suriname");
        COUNTRY_CALLING_CODES.put("598", "Uruguay");

        COUNTRY_CALLING_CODES.put("670", "East Timor");
        COUNTRY_CALLING_CODES.put("672", "Norfolk Island");
        COUNTRY_CALLING_CODES.put("673", "Brunei");
        COUNTRY_CALLING_CODES.put("674", "Nauru");
        COUNTRY_CALLING_CODES.put("675", "Papua New Guinea");
        COUNTRY_CALLING_CODES.put("676", "Tonga");
        COUNTRY_CALLING_CODES.put("677", "Solomon Islands");
        COUNTRY_CALLING_CODES.put("678", "Vanuatu");
        COUNTRY_CALLING_CODES.put("679", "Fiji");
        COUNTRY_CALLING_CODES.put("680", "Palau");
        COUNTRY_CALLING_CODES.put("681", "Wallis and Futuna");
        COUNTRY_CALLING_CODES.put("682", "Cook Islands");
        COUNTRY_CALLING_CODES.put("683", "Niue");
        COUNTRY_CALLING_CODES.put("685", "Samoa");
        COUNTRY_CALLING_CODES.put("686", "Kiribati");
        COUNTRY_CALLING_CODES.put("687", "New Caledonia");
        COUNTRY_CALLING_CODES.put("688", "Tuvalu");
        COUNTRY_CALLING_CODES.put("689", "French Polynesia");
        COUNTRY_CALLING_CODES.put("690", "Tokelau");
        COUNTRY_CALLING_CODES.put("691", "Micronesia");
        COUNTRY_CALLING_CODES.put("692", "Marshall Islands");

        COUNTRY_CALLING_CODES.put("850", "North Korea");
        COUNTRY_CALLING_CODES.put("852", "Hong Kong");
        COUNTRY_CALLING_CODES.put("853", "Macau");
        COUNTRY_CALLING_CODES.put("855", "Cambodia");
        COUNTRY_CALLING_CODES.put("856", "Laos");
        COUNTRY_CALLING_CODES.put("880", "Bangladesh");
        COUNTRY_CALLING_CODES.put("886", "Taiwan");

        COUNTRY_CALLING_CODES.put("960", "Maldives");
        COUNTRY_CALLING_CODES.put("961", "Lebanon");
        COUNTRY_CALLING_CODES.put("962", "Jordan");
        COUNTRY_CALLING_CODES.put("963", "Syria");
        COUNTRY_CALLING_CODES.put("964", "Iraq");
        COUNTRY_CALLING_CODES.put("965", "Kuwait");
        COUNTRY_CALLING_CODES.put("966", "Saudi Arabia");
        COUNTRY_CALLING_CODES.put("967", "Yemen");
        COUNTRY_CALLING_CODES.put("968", "Oman");
        COUNTRY_CALLING_CODES.put("970", "Palestine");
        COUNTRY_CALLING_CODES.put("971", "United Arab Emirates");
        COUNTRY_CALLING_CODES.put("972", "Israel");
        COUNTRY_CALLING_CODES.put("973", "Bahrain");
        COUNTRY_CALLING_CODES.put("974", "Qatar");
        COUNTRY_CALLING_CODES.put("975", "Bhutan");
        COUNTRY_CALLING_CODES.put("976", "Mongolia");
        COUNTRY_CALLING_CODES.put("977", "Nepal");
        COUNTRY_CALLING_CODES.put("992", "Tajikistan");
        COUNTRY_CALLING_CODES.put("993", "Turkmenistan");
        COUNTRY_CALLING_CODES.put("994", "Azerbaijan");
        COUNTRY_CALLING_CODES.put("995", "Georgia");
        COUNTRY_CALLING_CODES.put("996", "Kyrgyzstan");
        COUNTRY_CALLING_CODES.put("998", "Uzbekistan");
    }

    public static String getCountryFromPhone(String phone) {
        if (phone == null || phone.isEmpty()) {
            return null;
        }
        StringBuilder sb = new StringBuilder(phone.length());
        for (int i = 0; i < phone.length(); i++) {
            char c = phone.charAt(i);
            if (c >= '0' && c <= '9') {
                sb.append(c);
            }
        }
        if (sb.length() == 0) {
            return null;
        }
        String digits = sb.toString();

        for (int len = 4; len >= 2; len--) {
            if (digits.length() >= len) {
                String match = COUNTRY_CALLING_CODES.get(digits.substring(0, len));
                if (match != null) {
                    return match;
                }
            }
        }

        if (digits.startsWith("1")) {
            if (digits.length() >= 4) {
                String area = digits.substring(1, 4);
                if (CANADA_AREA_CODES.contains(area)) {
                    return "Canada";
                }
                return "United States";
            }
            return COUNTRY_CALLING_CODES.get("1");
        }

        if (digits.startsWith("7")) {
            if (digits.length() >= 2) {
                char second = digits.charAt(1);
                if (second == '0' || second == '6' || second == '7') {
                    return "Kazakhstan";
                }
                return "Russia";
            }
            return COUNTRY_CALLING_CODES.get("7");
        }

        if (digits.startsWith("262")) {
            String rest = digits.substring(3);
            if (rest.startsWith("269") || rest.startsWith("639")) {
                return "Mayotte";
            }
            return "Reunion";
        }

        if (digits.startsWith("599")) {
            String rest = digits.substring(3);
            if (!rest.isEmpty()) {
                char first = rest.charAt(0);
                if (first == '3' || first == '4' || first == '7') {
                    return "Caribbean Netherlands (Bonaire/Sint Eustatius/Saba)";
                }
            }
            return "Curacao";
        }

        return COUNTRY_CALLING_CODES.get(digits.substring(0, 1));
    }
}
