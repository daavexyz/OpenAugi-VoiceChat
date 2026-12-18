using System;
using System.Collections.Generic;
using System.Globalization;
using System.Web.Script.Serialization;

namespace OpenAugi
{
    /// <summary>Loose JSON access on top of the framework serializer: objects are dictionaries, arrays are object[].</summary>
    static class Json
    {
        static JavaScriptSerializer Serializer()
        {
            return new JavaScriptSerializer { MaxJsonLength = int.MaxValue, RecursionLimit = 512 };
        }

        public static Dictionary<string, object> ParseObject(string text)
        {
            var value = Serializer().DeserializeObject(text) as Dictionary<string, object>;
            if (value == null) throw new FormatException("A JSON object was expected.");
            return value;
        }

        public static object[] ParseArray(string text)
        {
            var value = Serializer().DeserializeObject(text) as object[];
            if (value == null) throw new FormatException("A JSON array was expected.");
            return value;
        }

        public static string Write(object value)
        {
            return Serializer().Serialize(value);
        }

        public static string Str(this Dictionary<string, object> obj, string key)
        {
            object value;
            if (obj == null || !obj.TryGetValue(key, out value) || value == null) return null;
            return Convert.ToString(value, CultureInfo.InvariantCulture);
        }

        public static Dictionary<string, object> Obj(this Dictionary<string, object> obj, string key)
        {
            object value;
            if (obj == null || !obj.TryGetValue(key, out value)) return null;
            return value as Dictionary<string, object>;
        }

        public static object[] Arr(this Dictionary<string, object> obj, string key)
        {
            object value;
            if (obj == null || !obj.TryGetValue(key, out value)) return new object[0];
            return value as object[] ?? new object[0];
        }

        public static long Long(this Dictionary<string, object> obj, string key)
        {
            object value;
            if (obj == null || !obj.TryGetValue(key, out value) || value == null) return 0;
            try
            {
                return Convert.ToInt64(value, CultureInfo.InvariantCulture);
            }
            catch (Exception)
            {
                return 0;
            }
        }

        public static bool Bool(this Dictionary<string, object> obj, string key)
        {
            object value;
            return obj != null && obj.TryGetValue(key, out value) && value is bool && (bool)value;
        }
    }
}
